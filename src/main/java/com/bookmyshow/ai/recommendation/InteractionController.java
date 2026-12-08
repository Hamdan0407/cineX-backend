package com.bookmyshow.ai.recommendation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/interactions")
@RequiredArgsConstructor
public class InteractionController {

    private final InteractionService interactionService;

    @PostMapping
    public ResponseEntity<Map<String, Object>> record(
            @Valid @RequestBody InteractionRequest request,
            Authentication authentication) {
        Long userId = extractUserId(authentication);
        UserInteraction saved = interactionService.recordInteraction(
                userId,
                request.getMovieId(),
                request.getTmdbId(),
                request.getEventType(),
                request.getCity()
        );
        return ResponseEntity.accepted().body(Map.of(
                "id", saved.getId(),
                "eventType", saved.getEventType().name(),
                "weight", saved.getWeight()
        ));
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
    public static class InteractionRequest {
        private Long movieId;
        private Long tmdbId;
        @NotNull
        private InteractionEventType eventType;
        private String city;
    }
}
