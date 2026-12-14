package com.cinex.catalog.legacy.service;

import com.cinex.catalog.legacy.dto.MovieGluShowtimeResponse;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.*;

@Service
public class MovieGluShowtimeService {
    private final MovieGluClient client;
    public MovieGluShowtimeService(MovieGluClient client) { this.client = client; }

    public List<MovieGluShowtimeResponse> filmShowTimes(int filmId, LocalDate date) {
        JsonNode root = client.get("filmShowTimes", Map.of("film_id", filmId, "date", date));
        List<MovieGluShowtimeResponse> result = new ArrayList<>();
        if (!root.path("film").isMissingNode()) {
            MovieGluShowtimeResponse response = new MovieGluShowtimeResponse();
            response.setMovieGluFilmId(filmId); response.setFilmName(root.path("film").path("film_name").asText(null));
            response.setLive(!"UNAVAILABLE".equals(root.path("state").asText()));
            List<MovieGluShowtimeResponse.Cinema> cinemas = new ArrayList<>();
            for (JsonNode cinema : root.path("cinemas")) {
                MovieGluShowtimeResponse.Cinema c = new MovieGluShowtimeResponse.Cinema(); c.setCinemaId(cinema.path("cinema_id").asInt());
                c.setCinemaName(cinema.path("cinema_name").asText()); c.setLogoUrl(cinema.path("logo_url").asText(null));
                c.setDistance(cinema.has("distance") ? cinema.get("distance").asDouble() : null);
                List<MovieGluShowtimeResponse.Showing> showings = new ArrayList<>();
                cinema.path("showings").fields().forEachRemaining(entry -> entry.getValue().path("times").forEach(time -> { var s = new MovieGluShowtimeResponse.Showing(); s.setFormat(entry.getKey()); s.setStartTime(time.path("start_time").asText()); s.setEndTime(time.path("end_time").asText()); showings.add(s); }));
                c.setShowings(showings); cinemas.add(c);
            }
            response.setCinemas(cinemas); result.add(response);
        }
        return result;
    }

    public JsonNode cinemaShowTimes(int cinemaId, LocalDate date) {
        return client.get("cinemaShowTimes", Map.of("cinema_id", cinemaId, "date", date));
    }

    public JsonNode filmShowTimesByTitle(String title, LocalDate date) {
        JsonNode films = client.get("filmsNowShowing", Map.of("n", 100));
        String wanted = normalize(title);
        for (JsonNode film : films.path("films")) {
            String name = film.path("film_name").asText("");
            if (normalize(name).equals(wanted)) {
                int id = film.path("film_id").asInt(0);
                if (id > 0) return client.get("filmShowTimes", Map.of("film_id", id, "date", date));
            }
        }
        return new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("state", "FILM_NOT_FOUND").put("message", "This film is not listed by MovieGlu for the configured territory.");
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}

