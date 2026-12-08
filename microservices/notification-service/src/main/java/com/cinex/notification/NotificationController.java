package com.cinex.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);

    @PostMapping("/booking-confirmed")
    public ResponseEntity<Map<String, Object>> bookingConfirmed(@RequestBody Map<String, Object> payload) {
        log.info("Processing booking confirmation notification: bookingId={}", payload.get("bookingId"));
        return ResponseEntity.accepted().body(Map.of(
                "status", "ACCEPTED",
                "bookingId", String.valueOf(payload.getOrDefault("bookingId", "unknown"))
        ));
    }
}
