package com.cinex.contracts;

import java.time.Instant;

/** Stable, non-sensitive public error envelope shared at HTTP boundaries. */
public record ApiErrorResponse(String code, String message, String correlationId, Instant timestamp) {
    public ApiErrorResponse(String code, String message, String correlationId) {
        this(code, message, correlationId, Instant.now());
    }
}
