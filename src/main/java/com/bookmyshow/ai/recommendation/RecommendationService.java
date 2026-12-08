package com.bookmyshow.ai.recommendation;

import com.bookmyshow.entity.Movie;
import com.bookmyshow.repository.MovieRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecommendationService {

    private final MovieRepository movieRepository;
    private final UserInteractionRepository interactionRepository;
    private final RecommendationFeedbackRepository feedbackRepository;

    @Cacheable(value = "recommendations", key = "'me_' + (#userId != null ? #userId : 'anon') + '_' + (#city != null ? #city : 'all')")
    public List<RecommendationDto> getPersonalizedRecommendations(Long userId, String city) {
        List<Movie> activeMovies = movieRepository.findAll().stream()
                .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                .toList();
        if (activeMovies.isEmpty()) {
            return List.of();
        }

        if (userId == null) {
            return rankTrending(activeMovies, "COLD_START", "Trending on CineX");
        }

        List<UserInteraction> history = interactionRepository.findTop50ByUserIdOrderByCreatedAtDesc(userId);
        if (history.isEmpty()) {
            return rankTrending(activeMovies, "COLD_START", "Popular in your city");
        }

        Map<Long, Integer> movieWeights = new HashMap<>();
        for (UserInteraction interaction : history) {
            if (interaction.getTmdbId() != null) {
                movieWeights.merge(interaction.getTmdbId(), interaction.getWeight(), Integer::sum);
            }
        }

        Map<String, Integer> genreAffinity = new HashMap<>();
        for (Movie movie : activeMovies) {
            Integer weight = movieWeights.get(movie.getTmdbId());
            if (weight != null && movie.getGenre() != null) {
                for (String genre : splitGenres(movie.getGenre())) {
                    genreAffinity.merge(genre, weight, Integer::sum);
                }
            }
        }

        int maxAffinity = genreAffinity.values().stream().max(Integer::compareTo).orElse(1);

        return activeMovies.stream()
                .map(movie -> {
                    double contentScore = computeGenreAffinity(movie.getGenre(), genreAffinity, maxAffinity);
                    double popularityScore = movie.getId() != null ? 0.5 : 0.4;
                    double hybridScore = (0.70 * contentScore) + (0.30 * popularityScore);
                    String reason = contentScore > 0.3
                            ? "Matches your interest in " + primaryGenre(movie.getGenre())
                            : "Recommended for you";
                    return toDto(movie, roundScore(hybridScore), "HYBRID", reason);
                })
                .sorted(Comparator.comparingDouble(RecommendationDto::getScore).reversed())
                .limit(12)
                .collect(Collectors.toList());
    }

    @Cacheable(value = "recommendations", key = "'similar_' + #movieId")
    public List<RecommendationDto> getSimilarMovies(Long movieId) {
        List<Movie> allMovies = movieRepository.findAll();
        Movie target = allMovies.stream()
                .filter(m -> movieId.equals(m.getId()) || movieId.equals(m.getTmdbId()))
                .findFirst()
                .orElse(null);
        if (target == null) {
            return List.of();
        }

        Set<String> targetGenres = splitGenres(target.getGenre());
        return allMovies.stream()
                .filter(m -> !m.getId().equals(target.getId()))
                .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                .map(m -> {
                    double sim = jaccard(targetGenres, splitGenres(m.getGenre()));
                    return toDto(m, roundScore(0.8 * sim + 0.2), "CONTENT_SIMILARITY",
                            "Similar to " + target.getTitle());
                })
                .sorted(Comparator.comparingDouble(RecommendationDto::getScore).reversed())
                .limit(10)
                .collect(Collectors.toList());
    }

    @Cacheable(value = "recommendations", key = "'trending_' + (#city != null ? #city : 'all')")
    public List<RecommendationDto> getTrendingMovies(String city) {
        List<Movie> activeMovies = movieRepository.findAll().stream()
                .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                .toList();
        return rankTrending(activeMovies, "TRENDING", "Trending now");
    }

    public RecommendationFeedback recordFeedback(Long userId, Long tmdbId, String feedbackType) {
        RecommendationFeedback feedback = new RecommendationFeedback();
        feedback.setUserId(userId != null ? userId : 0L);
        feedback.setTmdbId(tmdbId);
        feedback.setFeedbackType(feedbackType);
        return feedbackRepository.save(feedback);
    }

    private List<RecommendationDto> rankTrending(List<Movie> movies, String strategy, String reason) {
        return movies.stream()
                .limit(12)
                .map(m -> toDto(m, 0.75, strategy, reason))
                .collect(Collectors.toList());
    }

    private double computeGenreAffinity(String genreStr, Map<String, Integer> affinity, int maxAffinity) {
        Set<String> genres = splitGenres(genreStr);
        if (genres.isEmpty() || affinity.isEmpty()) {
            return 0.2;
        }
        int sum = 0;
        for (String g : genres) {
            sum += affinity.getOrDefault(g, 0);
        }
        return Math.min(1.0, (double) sum / (maxAffinity * genres.size()));
    }

    private Set<String> splitGenres(String genreStr) {
        if (genreStr == null || genreStr.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(genreStr.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(HashSet::new));
    }

    private String primaryGenre(String genreStr) {
        if (genreStr == null || genreStr.isBlank()) {
            return "Cinema";
        }
        return genreStr.split(",")[0].trim();
    }

    private double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(b);
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        return (double) intersection.size() / union.size();
    }

    private double roundScore(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private RecommendationDto toDto(Movie movie, double score, String strategy, String reason) {
        return new RecommendationDto(
                movie.getId(),
                movie.getTmdbId(),
                movie.getTitle(),
                movie.getGenre(),
                movie.getPosterPath(),
                score,
                strategy,
                reason
        );
    }
}
