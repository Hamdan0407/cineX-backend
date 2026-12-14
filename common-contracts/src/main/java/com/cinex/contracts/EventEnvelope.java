package com.cinex.contracts;

import java.time.Instant;
import java.util.Map;

/** Versioned event metadata; payload schemas remain owned by their event producer. */
public record EventEnvelope(
        String eventId,
        String eventType,
        int schemaVersion,
        Instant occurredAt,
        String correlationId,
        Map<String, Object> payload) {
}
