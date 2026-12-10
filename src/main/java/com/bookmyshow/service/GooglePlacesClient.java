package com.bookmyshow.service;

import com.bookmyshow.dto.GoogleTheatreResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.List;

@Component
public class GooglePlacesClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;

    public GooglePlacesClient(ObjectMapper mapper, @Value("${google.places.api-key:}") String apiKey) {
        this.client = RestClient.builder().baseUrl("https://places.googleapis.com/v1").build();
        this.mapper = mapper;
        this.apiKey = apiKey;
    }

    @RateLimiter(name = "googlePlaces")
    public List<GoogleTheatreResponse> searchMovieTheatres(String city, int pageSize, String pageToken) {
        if (apiKey.isBlank()) return List.of();
        String body = mapper.createObjectNode().put("textQuery", "movie theatres in " + city + ", India")
                .put("pageSize", pageSize).put("languageCode", "en")
                .put("includePureServiceAreaBusinesses", false)
                .toString();
        String response = client.post().uri(uri -> uri.path("/places:searchText")
                        .queryParamIfPresent("pageToken", java.util.Optional.ofNullable(pageToken).filter(t -> !t.isBlank())).build())
                .contentType(MediaType.APPLICATION_JSON).header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", "places.id,places.displayName,places.formattedAddress,places.location,places.rating,places.nationalPhoneNumber,places.websiteUri,places.googleMapsUri,nextPageToken")
                .body(body).retrieve().body(String.class);
        try {
            JsonNode root = mapper.readTree(response);
            List<GoogleTheatreResponse> theatres = new ArrayList<>();
            for (JsonNode place : root.path("places")) {
                GoogleTheatreResponse item = new GoogleTheatreResponse();
                item.setPlaceId(text(place, "id"));
                item.setName(place.path("displayName").path("text").asText("Cinema"));
                item.setAddress(text(place, "formattedAddress"));
                item.setLatitude(number(place.path("location"), "latitude"));
                item.setLongitude(number(place.path("location"), "longitude"));
                item.setRating(place.has("rating") ? place.get("rating").asDouble() : null);
                item.setPhoneNumber(text(place, "nationalPhoneNumber"));
                item.setWebsiteUri(text(place, "websiteUri"));
                item.setGoogleMapsUri(text(place, "googleMapsUri"));
                theatres.add(item);
            }
            return theatres;
        } catch (Exception ex) {
            throw new RestClientException("Invalid Google Places response", ex);
        }
    }

    private static String text(JsonNode node, String field) { return node.hasNonNull(field) ? node.get(field).asText() : null; }
    private static Double number(JsonNode node, String field) { return node.has(field) ? node.get(field).asDouble() : null; }
}
