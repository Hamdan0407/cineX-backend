package com.bookmyshow.controller;

import com.bookmyshow.service.ApifyBookmyshowClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/external/bookmyshow")
public class ApifyBookmyshowController {
    private final ApifyBookmyshowClient client;
    public ApifyBookmyshowController(ApifyBookmyshowClient client) { this.client = client; }

    @GetMapping("/movies")
    public ResponseEntity<?> movies(@RequestParam String city,
                                    @RequestParam(defaultValue = "1") int showtimeDays,
                                    @RequestParam(defaultValue = "20") int maxItems) {
        if (city == null || city.trim().length() < 2 || city.length() > 80)
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "A valid Indian city is required."));
        return ResponseEntity.ok(client.fetchMoviesRaw(city.trim(), showtimeDays, maxItems));
    }
}
