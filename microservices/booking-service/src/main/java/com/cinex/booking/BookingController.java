package com.cinex.booking;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/v2/bookings")
public class BookingController {

    private final Map<String, Map<String, Object>> idempotencyStore = new ConcurrentHashMap<>();

    @PostMapping
    public ResponseEntity<Map<String, Object>> createBooking(
            @RequestBody Map<String, Object> request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Map<String, Object> existing = idempotencyStore.get(idempotencyKey.trim());
            if (existing != null) {
                return ResponseEntity.status(HttpStatus.CREATED).body(existing);
            }
        }
        String bookingId = "CNX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Map<String, Object> response = Map.of(
                "bookingId", bookingId,
                "status", "PENDING_PAYMENT",
                "showId", String.valueOf(request.getOrDefault("showId", "1"))
        );
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            idempotencyStore.put(idempotencyKey.trim(), response);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
