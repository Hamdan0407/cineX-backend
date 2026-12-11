package com.bookmyshow.ai.tools;

import com.bookmyshow.dto.ShowResponse;
import com.bookmyshow.dto.ShowSeatDto;
import com.bookmyshow.dto.BookableMovieResponse;
import com.bookmyshow.entity.Movie;
import com.bookmyshow.repository.MovieRepository;
import com.bookmyshow.service.ShowService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class BookingAssistantTools {

    private final MovieRepository movieRepository;
    private final ShowService showService;

    private static final java.util.Set<String> STOP_WORDS = java.util.Set.of(
            "when", "is", "the", "a", "an", "in", "for", "to", "of", "are", "there", "any",
            "seat", "seats", "available", "show", "shows", "showtime", "showtimes",
            "ticket", "tickets", "movie", "movies", "what", "where", "can", "i", "book",
            "find", "me", "please", "tell", "about", "today", "tomorrow", "bengaluru", "chennai", "mumbai"
    );

    public List<Movie> searchMovies(String query) {
        if (query == null || query.isBlank()) {
            return movieRepository.findAll().stream()
                    .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                    .limit(5)
                    .toList();
        }
        String lower = query.toLowerCase(Locale.ROOT);
        List<String> keywords = java.util.Arrays.stream(lower.split("[^a-z0-9]+"))
                .filter(w -> w.length() >= 3 && !STOP_WORDS.contains(w))
                .toList();

        return movieRepository.findAll().stream()
                .filter(m -> {
                    String title = m.getTitle() != null ? m.getTitle().toLowerCase(Locale.ROOT) : "";
                    String genre = m.getGenre() != null ? m.getGenre().toLowerCase(Locale.ROOT) : "";
                    if (title.contains(lower) || genre.contains(lower)) {
                        return true;
                    }
                    for (String kw : keywords) {
                        if (title.contains(kw) || genre.contains(kw)) {
                            return true;
                        }
                        if (kw.length() >= 4 && title.contains(kw.substring(0, 4))) {
                            return true;
                        }
                    }
                    return false;
                })
                .limit(5)
                .toList();
    }

    public List<ShowResponse> getShowtimes(Long tmdbId, String city) {
        if (tmdbId == null || city == null || city.isBlank()) {
            return List.of();
        }
        return showService.getShowsByTmdbId(tmdbId, city, null).stream()
                .limit(6)
                .toList();
    }

    public List<BookableMovieResponse> getMoviesShowingInCity(String city) {
        if (city == null || city.isBlank()) return List.of();
        return showService.getBookableMovies(city, null).stream().limit(5).toList();
    }

    public List<ShowSeatDto> getSeatAvailability(Long showId) {
        return showId == null ? List.of() : showService.getShowSeats(showId);
    }
}
