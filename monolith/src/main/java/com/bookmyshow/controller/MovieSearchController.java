package com.bookmyshow.controller;

import com.bookmyshow.dto.MovieResponse;
import com.bookmyshow.search.MovieSearchService;
import com.bookmyshow.service.AdminAuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class MovieSearchController {
    private final MovieSearchService searchService;

    @GetMapping("/movies")
    public ResponseEntity<List<MovieResponse>> searchMovies(
            @RequestParam(required = false, defaultValue = "") String q,
            @RequestParam(required = false) String genre,
            @RequestParam(required = false) String language,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(searchService.search(q, genre, language, Math.max(page, 0), Math.min(Math.max(size, 1), 50)));
    }

    @GetMapping("/autocomplete")
    public ResponseEntity<List<String>> autocomplete(@RequestParam String q) {
        return ResponseEntity.ok(searchService.autocomplete(q));
    }

    @GetMapping("/suggestions")
    public ResponseEntity<List<MovieResponse>> suggestions(@RequestParam String q) {
        return ResponseEntity.ok(searchService.search(q, null, null, 0, 8));
    }

    @GetMapping("/trending")
    public ResponseEntity<List<MovieResponse>> trending(@RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(searchService.trending(limit));
    }

    @RestController
    @RequestMapping("/api/admin/search")
    @RequiredArgsConstructor
    public static class AdminSearchController {
        private final MovieSearchService searchService;
        private final AdminAuthService adminAuthService;

        @GetMapping("/status")
        public ResponseEntity<Map<String, Object>> status() {
            adminAuthService.validateAdmin();
            return ResponseEntity.ok(searchService.status());
        }

        @PostMapping("/reindex")
        public ResponseEntity<Map<String, Object>> reindex() {
            adminAuthService.validateAdmin();
            return ResponseEntity.ok(Map.of("indexedMovies", searchService.reindexAll()));
        }
    }
}
