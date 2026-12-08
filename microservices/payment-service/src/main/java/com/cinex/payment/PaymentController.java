package com.cinex.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v2/payments")
public class PaymentController {

    @PostMapping("/orders")
    public ResponseEntity<Map<String, Object>> createOrder(@RequestBody Map<String, Object> request) {
        return ResponseEntity.ok(Map.of(
                "orderId", "order_" + UUID.randomUUID().toString().substring(0, 8),
                "bookingId", String.valueOf(request.getOrDefault("bookingId", "unknown")),
                "currency", "INR",
                "status", "CREATED"
        ));
    }
}
