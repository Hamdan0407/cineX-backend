package com.bookmyshow.ai.tools;

import com.bookmyshow.dto.ShowResponse;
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

    public List<Movie> searchMovies(String query) {
        if (query == null || query.isBlank()) {
            return movieRepository.findAll().stream()
                    .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                    .limit(5)
                    .toList();
        }
        String lower = query.toLowerCase(Locale.ROOT);
        return movieRepository.findAll().stream()
                .filter(m -> Boolean.TRUE.equals(m.getCatalogActive()))
                .filter(m -> (m.getTitle() != null && m.getTitle().toLowerCase(Locale.ROOT).contains(lower))
                        || (m.getGenre() != null && m.getGenre().toLowerCase(Locale.ROOT).contains(lower)))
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
}
