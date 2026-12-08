package com.bookmyshow.ai.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class AiMetrics {

    private final Counter chatRequests;
    private final Counter recommendationRequests;
    private final Counter predictionRequests;

    public AiMetrics(MeterRegistry registry) {
        this.chatRequests = Counter.builder("cinex.ai.chat.requests")
                .description("Total AI assistant chat requests")
                .register(registry);
        this.recommendationRequests = Counter.builder("cinex.ai.recommendations.requests")
                .description("Total AI recommendation requests")
                .register(registry);
        this.predictionRequests = Counter.builder("cinex.ai.predictions.requests")
                .description("Total AI demand prediction requests")
                .register(registry);
    }

    public void incrementChat() {
        chatRequests.increment();
    }

    public void incrementRecommendations() {
        recommendationRequests.increment();
    }

    public void incrementPredictions() {
        predictionRequests.increment();
    }
}
