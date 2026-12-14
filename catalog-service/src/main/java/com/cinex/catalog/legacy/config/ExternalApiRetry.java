package com.cinex.catalog.legacy.config;

import java.time.Duration;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/** Retries only transient failures from safe provider reads, without logging URLs or response bodies. */
@Component
public class ExternalApiRetry {
    private static final Logger log = LoggerFactory.getLogger(ExternalApiRetry.class);
    private final int maxAttempts;
    private final Duration backoff;

    public ExternalApiRetry(@Value("${cinex.external-api.retry.max-attempts:2}") int maxAttempts,
                            @Value("${cinex.external-api.retry.backoff:150ms}") Duration backoff) {
        this.maxAttempts = Math.max(1, Math.min(maxAttempts, 3));
        this.backoff = backoff.isNegative() ? Duration.ZERO : backoff;
    }

    public <T> T execute(String provider, Supplier<T> request) {
        for (int attempt = 1; ; attempt++) {
            try {
                return request.get();
            } catch (RuntimeException failure) {
                if (attempt >= maxAttempts || !isRetryable(failure)) throw failure;
                log.warn("{} transient request failure; attempt {}/{} ({})", provider, attempt,
                        maxAttempts, failureCategory(failure));
                pause();
            }
        }
    }

    public static boolean isRetryable(Throwable failure) {
        if (failure instanceof RestClientResponseException response) {
            int status = response.getStatusCode().value();
            return status == 429 || response.getStatusCode().is5xxServerError();
        }
        return failure instanceof ResourceAccessException;
    }

    /** Keep malformed payloads, auth errors, and other non-transient outcomes out of breaker statistics. */
    public static boolean isIgnoredForCircuitBreaker(Throwable failure) {
        return !isRetryable(failure);
    }

    public static String failureCategory(Throwable failure) {
        if (failure instanceof RestClientResponseException response) {
            return "HTTP " + response.getStatusCode().value();
        }
        if (failure instanceof ResourceAccessException) return "connection-or-timeout";
        return failure.getClass().getSimpleName();
    }

    private void pause() {
        if (backoff.isZero()) return;
        try {
            Thread.sleep(backoff.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry provider request", interrupted);
        }
    }
}
