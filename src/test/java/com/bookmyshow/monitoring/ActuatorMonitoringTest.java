package com.bookmyshow.monitoring;

import com.bookmyshow.BookmyshowApplication;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = BookmyshowApplication.class)
@AutoConfigureMockMvc
public class ActuatorMonitoringTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CineXMetricsService metricsService;

    @Autowired
    private Tracer tracer;

    @Test
    @DisplayName("Verify /actuator/health returns UP with Custom Health Details")
    void testActuatorHealthEndpoint() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.cineX.details.database").value("UP"))
                .andExpect(jsonPath("$.components.cineX.details.razorpayGateway").exists());
    }

    @Test
    @DisplayName("Verify /actuator/metrics contains custom business metrics")
    void testActuatorMetricsEndpoint() throws Exception {
        // Trigger a metric event to ensure registration
        metricsService.recordBookingAttempt();

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cinex.bookings.attempts.total")))
                .andExpect(content().string(containsString("cinex.tickets.generated.total")));
    }

    @Test
    @DisplayName("Verify /actuator/prometheus exports valid Prometheus scrape format")
    void testActuatorPrometheusEndpoint() throws Exception {
        metricsService.recordBookingAttempt();

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cinex_bookings_attempts_total")));
    }

    @Test
    @DisplayName("Verify OpenTelemetry bridge can create a correlated trace span")
    void testTracingBridgeCreatesTraceContext() {
        Span span = tracer.nextSpan().name("phase1-tracing-verification").start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            assertNotNull(span.context().traceId());
            assertFalse(span.context().traceId().isBlank());
        } finally {
            span.end();
        }
    }
}
