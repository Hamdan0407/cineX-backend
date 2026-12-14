package com.bookmyshow.monitoring;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureObservability
class OtlpExportIntegrationTest {
    static final CountDownLatch received = new CountDownLatch(1);
    static final HttpServer receiver;
    static {
        try {
            receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            receiver.createContext("/v1/traces", exchange -> {
                byte[] body = exchange.getRequestBody().readAllBytes();
                if ("POST".equals(exchange.getRequestMethod()) && body.length > 0) received.countDown();
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            receiver.start();
        } catch (java.io.IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
    @DynamicPropertySource static void exportConfiguration(DynamicPropertyRegistry properties) {
        properties.add("management.otlp.tracing.export.enabled", () -> true);
        properties.add("management.otlp.tracing.endpoint", () -> "http://127.0.0.1:" + receiver.getAddress().getPort() + "/v1/traces");
        properties.add("management.tracing.sampling.probability", () -> 1.0);
    }
    @Autowired Tracer tracer;
    @AfterAll static void stopReceiver() { receiver.stop(0); }
    @Test void springManagedTracerExportsToIsolatedOtlpReceiver() throws Exception {
        var span = tracer.nextSpan().name("phase2-otlp-export").start();
        span.end();
        assertTrue(received.await(25, TimeUnit.SECONDS), "No OTLP payload received from the Spring tracing exporter");
    }
}
