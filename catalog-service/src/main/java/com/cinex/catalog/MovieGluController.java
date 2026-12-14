package com.cinex.catalog;

import com.cinex.catalog.legacy.dto.MovieGluShowtimeResponse;
import com.cinex.catalog.legacy.service.MovieGluClient;
import com.cinex.catalog.legacy.service.MovieGluShowtimeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/movieglu")
public class MovieGluController {
    private final MovieGluClient client;
    private final MovieGluShowtimeService showtimeService;
    public MovieGluController(MovieGluClient client, MovieGluShowtimeService showtimeService) { this.client = client; this.showtimeService = showtimeService; }

    @GetMapping("/films/now-showing")
    public ResponseEntity<?> filmsNowShowing(@RequestParam(defaultValue = "25") int limit) { return ResponseEntity.ok(client.get("filmsNowShowing", Map.of("n", Math.min(Math.max(limit, 1), 25)))); }

    @GetMapping("/showtimes")
    public ResponseEntity<List<MovieGluShowtimeResponse>> filmShowTimes(@RequestParam int filmId, @RequestParam LocalDate date) { return ResponseEntity.ok(showtimeService.filmShowTimes(filmId, date)); }

    @GetMapping("/showtimes/by-title")
    public ResponseEntity<?> filmShowTimesByTitle(@RequestParam String title, @RequestParam LocalDate date) {
        return ResponseEntity.ok(showtimeService.filmShowTimesByTitle(title, date));
    }

    @GetMapping("/cinema-showtimes")
    public ResponseEntity<?> cinemaShowTimes(@RequestParam int cinemaId, @RequestParam LocalDate date) {
        return ResponseEntity.ok(showtimeService.cinemaShowTimes(cinemaId, date));
    }

    @GetMapping("/cinemas-nearby")
    public ResponseEntity<?> cinemasNearby(@RequestParam(defaultValue = "25") int limit) { return ResponseEntity.ok(client.get("cinemasNearby", Map.of("n", Math.min(Math.max(limit, 1), 25)))); }

    @GetMapping("/cinema/{cinemaId}")
    public ResponseEntity<?> cinemaDetails(@PathVariable int cinemaId) { return ResponseEntity.ok(client.get("cinemaDetails", Map.of("cinema_id", cinemaId))); }
}

