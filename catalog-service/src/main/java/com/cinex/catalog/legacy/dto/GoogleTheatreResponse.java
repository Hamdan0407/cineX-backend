package com.cinex.catalog.legacy.dto;

import lombok.Data;

@Data
public class GoogleTheatreResponse {
    private String placeId;
    private String name;
    private String address;
    private Double latitude;
    private Double longitude;
    private Double rating;
    private String phoneNumber;
    private String websiteUri;
    private String googleMapsUri;
    private boolean bookingEnabled;
}

