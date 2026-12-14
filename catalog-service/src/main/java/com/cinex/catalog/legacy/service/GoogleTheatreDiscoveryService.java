package com.cinex.catalog.legacy.service;

import com.cinex.catalog.legacy.dto.GoogleTheatreResponse;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class GoogleTheatreDiscoveryService {
    private final GooglePlacesClient client;
    public GoogleTheatreDiscoveryService(GooglePlacesClient client) { this.client = client; }
    public List<GoogleTheatreResponse> find(String city, int pageSize, String pageToken) {
        return client.searchMovieTheatres(city.trim(), Math.min(Math.max(pageSize, 1), 20), pageToken).stream()
                .filter(t -> t.getPlaceId() != null)
                .collect(Collectors.toMap(GoogleTheatreResponse::getPlaceId, Function.identity(), (a, b) -> a, java.util.LinkedHashMap::new))
                .values().stream().toList();
    }
}

