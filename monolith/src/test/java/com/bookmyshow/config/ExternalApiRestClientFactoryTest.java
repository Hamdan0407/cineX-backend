package com.bookmyshow.config;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;
import io.micrometer.observation.ObservationRegistry;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertThrows;

class ExternalApiRestClientFactoryTest {
    @Test
    void abortsAnUpstreamThatExceedsTheConfiguredReadTimeout() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(1_000);
                byte[] body = "late".getBytes();
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.io.IOException ignored) {
                // The client is expected to close the timed-out socket.
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var client = new ExternalApiRestClientFactory(Duration.ofSeconds(1), Duration.ofMillis(100),
                    ObservationRegistry.NOOP, org.springframework.web.client.RestClient.builder()).create();
            assertThrows(RestClientException.class, () -> client.get()
                    .uri("http://127.0.0.1:" + server.getAddress().getPort() + "/slow")
                    .retrieve().body(String.class));
        } finally {
            server.stop(0);
        }
    }
}
