package com.cinex.catalog;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    private static final List<Map<String, Object>> CITIES = List.of(
            Map.of("id", "mumbai", "name", "Mumbai", "state", "Maharashtra", "cinexAvailable", true),
            Map.of("id", "delhi-ncr", "name", "Delhi NCR", "state", "Delhi", "cinexAvailable", true),
            Map.of("id", "bengaluru", "name", "Bengaluru", "state", "Karnataka", "cinexAvailable", true),
            Map.of("id", "hyderabad", "name", "Hyderabad", "state", "Telangana", "cinexAvailable", true),
            Map.of("id", "chennai", "name", "Chennai", "state", "Tamil Nadu", "cinexAvailable", true)
    );

    private static final List<Map<String, Object>> EXPERIENCES = List.of(
            Map.of("id", "mov-1", "category", "movies", "title", "Dune: Part Three", "format", "IMAX 70mm", "city", "Mumbai"),
            Map.of("id", "mov-2", "category", "movies", "title", "Spider-Man: Brand New Day", "format", "IMAX 3D", "city", "Mumbai"),
            Map.of("id", "evt-1", "category", "events", "title", "CineX Indie Film Festival", "format", "Live Screening", "city", "Mumbai"),
            Map.of("id", "din-1", "category", "dining", "title", "The Screening Room Bistro", "format", "Pre-Show Dining", "city", "Mumbai")
    );

    @GetMapping("/cities")
    public ResponseEntity<List<Map<String, Object>>> getCities() {
        return ResponseEntity.ok(CITIES);
    }

    @GetMapping("/cities/search")
    public ResponseEntity<List<Map<String, Object>>> searchCities(@RequestParam(defaultValue = "") String q) {
        String query = q.trim().toLowerCase();
        if (query.isEmpty()) {
            return ResponseEntity.ok(CITIES);
        }
        return ResponseEntity.ok(
                CITIES.stream()
                        .filter(c -> String.valueOf(c.get("name")).toLowerCase().contains(query))
                        .toList()
        );
    }

    @GetMapping("/discover")
    public ResponseEntity<Map<String, Object>> discover(
            @RequestParam(defaultValue = "Mumbai") String city,
            @RequestParam(defaultValue = "all") String category) {
        String cat = category.trim().toLowerCase();
        List<Map<String, Object>> items = EXPERIENCES.stream()
                .filter(e -> String.valueOf(e.get("city")).equalsIgnoreCase(city))
                .filter(e -> cat.equals("all") || String.valueOf(e.get("category")).equalsIgnoreCase(cat))
                .toList();
        return ResponseEntity.ok(Map.of(
                "city", city,
                "category", cat,
                "count", items.size(),
                "items", items
        ));
    }
}
