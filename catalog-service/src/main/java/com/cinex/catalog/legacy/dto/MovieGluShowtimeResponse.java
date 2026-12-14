package com.cinex.catalog.legacy.dto;

import lombok.Data;
import java.util.List;

@Data
public class MovieGluShowtimeResponse {
    private String filmName;
    private Integer movieGluFilmId;
    private List<Cinema> cinemas;
    private boolean live;
    private String message;

    @Data public static class Cinema {
        private Integer cinemaId;
        private String cinemaName;
        private String address;
        private String logoUrl;
        private Double distance;
        private List<Showing> showings;
    }
    @Data public static class Showing {
        private String format;
        private String language;
        private String startTime;
        private String endTime;
        private String bookingUrl;
    }
}

