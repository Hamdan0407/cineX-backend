package com.cinex.catalog.legacy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/** Builds bounded HTTP clients for non-payment upstream APIs. */
@Component
public class ExternalApiRestClientFactory {
    private final RestClient client;

    public ExternalApiRestClientFactory(
            @Value("${cinex.external-api.connect-timeout:2s}") Duration connectTimeout,
            @Value("${cinex.external-api.read-timeout:5s}") Duration readTimeout,
            ObservationRegistry observationRegistry,
            RestClient.Builder restClientBuilder) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        this.client = restClientBuilder.clone()
                .requestFactory(requestFactory)
                .observationRegistry(observationRegistry)
                .defaultHeader("User-Agent", "CineX/1.0")
                .defaultHeader("Accept", "application/json")
                .build();
    }

    public RestClient create() {
        return client;
    }
}

