package com.bookmyshow.search;

import com.bookmyshow.entity.Movie;
import com.bookmyshow.entity.SearchOutboxEvent;
import com.bookmyshow.repository.SearchOutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SearchOutboxService {
    private final SearchOutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    @Transactional
    public void recordUpsert(Movie movie) {
        record("MOVIE_UPSERT", movie, moviePayload(movie));
    }

    @Transactional
    public void recordDelete(Long movieId) {
        record("MOVIE_DELETE", movieId, "{\"id\":" + movieId + "}");
    }

    private void record(String type, Movie movie, Map<String, Object> payload) {
        try {
            record(type, movie.getId(), objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {
            throw new IllegalStateException("Could not serialize search outbox event", ex);
        }
    }

    private void record(String type, Long movieId, String payload) {
        SearchOutboxEvent event = new SearchOutboxEvent();
        event.setEventType(type);
        event.setMovieId(movieId);
        event.setPayload(payload);
        event.setNextAttemptAt(Instant.now());
        repository.save(event);
    }

    private Map<String, Object> moviePayload(Movie movie) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("id", movie.getId());
        payload.put("title", safe(movie.getTitle()));
        payload.put("description", safe(movie.getDescription()));
        payload.put("genre", safe(movie.getGenre()));
        payload.put("language", safe(movie.getLanguage()));
        payload.put("cast", safe(movie.getCast()));
        payload.put("releaseDate", movie.getReleaseDate());
        payload.put("posterPath", safe(movie.getPosterPath()));
        payload.put("status", safe(movie.getStatus()));
        payload.put("catalogActive", Boolean.TRUE.equals(movie.getCatalogActive()));
        return payload;
    }

    private String safe(String value) { return value == null ? "" : value; }
}
