package com.bookmyshow.ai.recommendation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/recommendations")
@RequiredArgsConstructor
public class RecommendationController {

    private final RecommendationService recommendationService;

    @GetMapping("/me")
    public ResponseEntity<List<RecommendationDto>> getMyRecommendations(
            @RequestParam(required = false) String city,
            Authentication authentication) {
        Long userId = extractUserId(authentication);
        return ResponseEntity.ok(recommendationService.getPersonalizedRecommendations(userId, city));
    }

    @GetMapping("/similar/{movieId}")
    public ResponseEntity<List<RecommendationDto>> getSimilarMovies(@PathVariable Long movieId) {
        return ResponseEntity.ok(recommendationService.getSimilarMovies(movieId));
    }

    @GetMapping("/trending")
    public ResponseEntity<List<RecommendationDto>> getTrending(@RequestParam(required = false) String city) {
        return ResponseEntity.ok(recommendationService.getTrendingMovies(city));
    }

    @PostMapping("/feedback")
    public ResponseEntity<Map<String, Object>> submitFeedback(
            @Valid @RequestBody FeedbackRequest request,
            Authentication authentication) {
        Long userId = extractUserId(authentication);
        RecommendationFeedback saved = recommendationService.recordFeedback(
                userId, request.getTmdbId(), request.getFeedbackType());
        return ResponseEntity.ok(Map.of("id", saved.getId(), "status", "RECORDED"));
    }

    private Long extractUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        try {
            return Long.parseLong(authentication.getName());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Data
    public static class FeedbackRequest {
        @NotNull
        private Long tmdbId;
        @NotBlank
        private String feedbackType;
    }
}
