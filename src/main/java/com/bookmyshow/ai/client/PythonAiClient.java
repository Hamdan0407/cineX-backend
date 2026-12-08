package com.bookmyshow.ai.client;

import com.bookmyshow.ai.config.AiProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Slf4j
@Component
public class PythonAiClient {

    private final RestClient restClient;

    public PythonAiClient(AiProperties aiProperties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(aiProperties.getTimeoutMs());
        factory.setReadTimeout(aiProperties.getTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(aiProperties.getServiceUrl())
                .requestFactory(factory)
                .build();
    }

    @CircuitBreaker(name = "pythonAiService", fallbackMethod = "healthFallback")
    @SuppressWarnings("unchecked")
    public Map<String, Object> checkHealth() {
        return restClient.get()
                .uri("/health")
                .retrieve()
                .body(Map.class);
    }

    public Map<String, Object> healthFallback(Throwable t) {
        log.warn("Python AI service unavailable: {}", t.getMessage());
        return Map.of("status", "DOWN", "reason", t.getMessage() != null ? t.getMessage() : "unavailable");
    }
}
