package com.cinex.gateway;

import java.net.ConnectException;
import java.net.SocketException;
import java.io.IOException;
import java.util.concurrent.TimeoutException;

import com.cinex.contracts.ApiErrorResponse;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.PrematureCloseException;
import tools.jackson.databind.ObjectMapper;

/** Gives framework-generated upstream timeout responses the same stable envelope as other gateway errors. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayWebExceptionHandler implements WebExceptionHandler {
    private final ObjectMapper mapper;

    public GatewayWebExceptionHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        HttpStatus status = containsCause(error, TimeoutException.class) || containsCause(error, ReadTimeoutException.class)
                || containsStatus(error, HttpStatus.GATEWAY_TIMEOUT)
                ? HttpStatus.GATEWAY_TIMEOUT
                : containsCause(error, ConnectException.class) || containsCause(error, SocketException.class)
                || containsCause(error, IOException.class) || containsCause(error, WebClientRequestException.class)
                || containsCause(error, PrematureCloseException.class)
                || containsStatus(error, HttpStatus.SERVICE_UNAVAILABLE)
                ? HttpStatus.SERVICE_UNAVAILABLE : null;
        if (status == null || exchange.getResponse().isCommitted()) return Mono.error(error);

        String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        ApiErrorResponse response = status == HttpStatus.GATEWAY_TIMEOUT
                ? new ApiErrorResponse("UPSTREAM_TIMEOUT", "The service did not respond in time", correlationId)
                : new ApiErrorResponse("UPSTREAM_UNAVAILABLE", "The requested service is temporarily unavailable", correlationId);
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().set("Cache-Control", "no-store");
        try {
            return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory()
                    .wrap(mapper.writeValueAsBytes(response))));
        } catch (Exception serializationFailure) {
            return Mono.error(serializationFailure);
        }
    }

    private static boolean containsCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (type.isInstance(current)) return true;
            if (current.getCause() == current) break;
        }
        return false;
    }

    private static boolean containsStatus(Throwable error, HttpStatus status) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof ResponseStatusException response
                    && response.getStatusCode().value() == status.value()) return true;
            if (current.getCause() == current) break;
        }
        return false;
    }
}
