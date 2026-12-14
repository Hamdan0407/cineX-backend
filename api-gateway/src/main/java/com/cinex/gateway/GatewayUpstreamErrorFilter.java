package com.cinex.gateway;

import java.net.ConnectException;
import java.net.SocketException;
import java.io.IOException;
import java.util.concurrent.TimeoutException;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ServerWebExchange;

import com.cinex.contracts.ApiErrorResponse;
import tools.jackson.databind.ObjectMapper;
import io.netty.handler.timeout.ReadTimeoutException;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.PrematureCloseException;

/** Converts upstream connection/time-out failures to stable JSON without retrying writes. */
@Component
public class GatewayUpstreamErrorFilter implements GlobalFilter, Ordered {
    private final ObjectMapper mapper;

    public GatewayUpstreamErrorFilter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, org.springframework.cloud.gateway.filter.GatewayFilterChain chain) {
        return chain.filter(exchange).onErrorResume(error -> {
            HttpStatus status = containsCause(error, TimeoutException.class) || containsCause(error, ReadTimeoutException.class)
                    ? HttpStatus.GATEWAY_TIMEOUT
                    : containsCause(error, ConnectException.class) || containsCause(error, SocketException.class)
                    || containsCause(error, IOException.class) || containsCause(error, WebClientRequestException.class)
                    || containsCause(error, PrematureCloseException.class)
                    ? HttpStatus.SERVICE_UNAVAILABLE : null;
            if (status == null || exchange.getResponse().isCommitted()) return Mono.error(error);
            exchange.getResponse().setStatusCode(status);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            exchange.getResponse().getHeaders().set("Cache-Control", "no-store");
            String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
            ApiErrorResponse body = status == HttpStatus.GATEWAY_TIMEOUT
                    ? new ApiErrorResponse("UPSTREAM_TIMEOUT", "The service did not respond in time", correlationId)
                    : new ApiErrorResponse("UPSTREAM_UNAVAILABLE", "The requested service is temporarily unavailable", correlationId);
            try {
                byte[] bytes = mapper.writeValueAsBytes(body);
                DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
                return exchange.getResponse().writeWith(Mono.just(buffer));
            } catch (Exception serializationFailure) {
                return exchange.getResponse().setComplete();
            }
        });
    }

    private static boolean containsCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (type.isInstance(current)) return true;
            if (current.getCause() == current) break;
        }
        return false;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
