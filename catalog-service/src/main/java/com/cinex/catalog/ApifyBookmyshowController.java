package com.cinex.catalog;

import com.cinex.catalog.legacy.service.ApifyBookmyshowClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/external/bookmyshow")
public class ApifyBookmyshowController {
    private final ApifyBookmyshowClient client;
    private final ObjectMapper mapper;
    public ApifyBookmyshowController(ApifyBookmyshowClient client, ObjectMapper mapper) { this.client = client; this.mapper = mapper; }

    @GetMapping("/movies")
    public ResponseEntity<?> movies(@RequestParam String city,
                                    @RequestParam(defaultValue = "1") int showtimeDays,
                                    @RequestParam(defaultValue = "20") int maxItems) {
        if (city == null || city.trim().length() < 2 || city.length() > 80)
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "A valid Indian city is required."));
        try { return ResponseEntity.ok(mapper.readTree(client.fetchMoviesJson(city.trim(), showtimeDays, maxItems))); }
        catch (Exception ex) { return ResponseEntity.internalServerError().body(java.util.Map.of("state", "UNAVAILABLE", "message", "Apify response could not be decoded.")); }
    }
}

