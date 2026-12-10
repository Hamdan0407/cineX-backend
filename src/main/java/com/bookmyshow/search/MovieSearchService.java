package com.bookmyshow.search;

import com.bookmyshow.dto.MovieResponse;
import com.bookmyshow.entity.Movie;
import com.bookmyshow.repository.MovieRepository;
import com.bookmyshow.service.MovieService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpEntity;
import org.apache.http.util.EntityUtils;
import org.opensearch.client.Request;
import org.opensearch.client.Response;
import org.opensearch.client.RestClient;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class MovieSearchService {
    private final RestClient client;
    private final OpenSearchProperties properties;
    private final MovieRepository movieRepository;
    private final MovieService movieService;
    private final ObjectMapper objectMapper;

    public List<MovieResponse> search(String query, String genre, String language, int page, int size) {
        if (!properties.isEnabled() || query == null || query.isBlank()) {
            return fallback(query, genre, language, page, size);
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of("from", page * size, "size", size,
                    "query", Map.of("bool", Map.of("must", Map.of("multi_match", Map.of(
                            "query", query, "fields", List.of("title^5", "title.autocomplete^3", "description", "genre", "language", "cast"), "fuzziness", "AUTO")),
                            "filter", filters(genre, language))),
                    "highlight", Map.of("fields", Map.of("title", Map.of(), "description", Map.of()))));
            Request request = new Request("POST", "/" + properties.getIndexAlias() + "/_search");
            request.setJsonEntity(body);
            Response response = client.performRequest(request);
            JsonNode hits = objectMapper.readTree(EntityUtils.toString(response.getEntity())).path("hits").path("hits");
            List<MovieResponse> results = new ArrayList<>();
            List<MovieResponse> titleMatches = new ArrayList<>();
            for (JsonNode hit : hits) {
                long id = hit.path("_source").path("id").asLong(hit.path("_id").asLong());
                movieRepository.findById(id).map(movie -> {
                    MovieResponse result = movieService.toSearchResponse(movie);
                    if (isLikelyTitleMatch(query, movie.getTitle())) titleMatches.add(result);
                    return result;
                }).ifPresent(results::add);
            }
            if (!titleMatches.isEmpty()) return titleMatches;
            List<MovieResponse> fuzzyMatches = fuzzyFallback(query, genre, language, page, size);
            // Never expose OpenSearch's broad description/cast fuzzy hits when no
            // movie title is relevant. A search with no title match must be empty.
            return fuzzyMatches;
        } catch (Exception ex) {
            log.warn("OpenSearch unavailable; using PostgreSQL fallback: {}", ex.getMessage());
            return fallback(query, genre, language, page, size);
        }
    }

    public List<String> autocomplete(String query) {
        return fallback(query, null, null, 0, 8).stream().map(MovieResponse::getTitle).toList();
    }

    public List<MovieResponse> trending(int limit) {
        return movieRepository.findByCatalogActiveTrue().stream()
                .sorted(Comparator.comparing(Movie::getTitle, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .limit(Math.max(1, Math.min(limit, 50))).map(movieService::toSearchResponse).toList();
    }

    public void index(Movie movie) {
        if (!properties.isEnabled() || movie.getId() == null) return;
        try {
            String body = objectMapper.writeValueAsString(document(movie));
            Request request = new Request("PUT", "/" + properties.getIndexAlias() + "/_doc/" + movie.getId());
            request.setJsonEntity(body);
            client.performRequest(request);
        } catch (Exception ex) {
            log.warn("Movie {} was not indexed; PostgreSQL remains source of truth: {}", movie.getId(), ex.getMessage());
        }
    }

    public void deleteIndex(Long movieId) {
        if (!properties.isEnabled() || movieId == null) return;
        try {
            client.performRequest(new Request("DELETE", "/" + properties.getIndexAlias() + "/_doc/" + movieId));
        } catch (Exception ex) {
            log.debug("Movie {} was not present in the search index: {}", movieId, ex.getMessage());
        }
    }

    public Map<String, Object> status() {
        return Map.of("enabled", properties.isEnabled(), "alias", properties.getIndexAlias(), "fallback", true);
    }

    public int reindexAll() {
        if (!properties.isEnabled()) return 0;
        String versioned = properties.getIndexPrefix() + Instant.now().toEpochMilli();
        ensureIndex(versioned);
        int count = 0;
        for (Movie movie : movieRepository.findByCatalogActiveTrue()) {
            indexInto(versioned, movie);
            count++;
        }
        switchAlias(versioned);
        return count;
    }

    private void ensureIndex(String versioned) {
        try {
            Request create = new Request("PUT", "/" + versioned);
            create.setJsonEntity("{\"settings\":{\"number_of_shards\":1,\"number_of_replicas\":0},\"mappings\":{\"properties\":{\"title\":{\"type\":\"text\",\"fields\":{\"keyword\":{\"type\":\"keyword\"}}},\"description\":{\"type\":\"text\"},\"genre\":{\"type\":\"text\"},\"language\":{\"type\":\"keyword\"},\"cast\":{\"type\":\"text\"},\"releaseDate\":{\"type\":\"date\"},\"catalogActive\":{\"type\":\"boolean\"}}}}");
            client.performRequest(create);
        } catch (Exception ex) {
            log.debug("OpenSearch index {} already exists: {}", versioned, ex.getMessage());
        }
    }

    private void switchAlias(String versioned) {
        try {
            Request alias = new Request("POST", "/_aliases");
            alias.setJsonEntity("{\"actions\":[{\"remove\":{\"index\":\"*\",\"alias\":\"" + properties.getIndexAlias() + "\"}},{\"add\":{\"index\":\"" + versioned + "\",\"alias\":\"" + properties.getIndexAlias() + "\"}}]}");
            client.performRequest(alias);
        } catch (Exception ex) {
            log.warn("Could not switch OpenSearch alias {}: {}", properties.getIndexAlias(), ex.getMessage());
        }
    }

    private void indexInto(String index, Movie movie) {
        if (movie.getId() == null) return;
        try {
            String body = objectMapper.writeValueAsString(document(movie));
            Request request = new Request("PUT", "/" + index + "/_doc/" + movie.getId());
            request.setJsonEntity(body);
            client.performRequest(request);
        } catch (Exception ex) {
            log.warn("Movie {} was not indexed into {}: {}", movie.getId(), index, ex.getMessage());
        }
    }

    private Map<String, Object> document(Movie movie) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("id", movie.getId()); doc.put("title", value(movie.getTitle()));
        doc.put("description", value(movie.getDescription())); doc.put("genre", value(movie.getGenre()));
        doc.put("language", value(movie.getLanguage())); doc.put("cast", value(movie.getCast()));
        doc.put("releaseDate", movie.getReleaseDate()); doc.put("posterUrl", value(movie.getPosterPath()));
        doc.put("status", value(movie.getStatus())); doc.put("catalogActive", Boolean.TRUE.equals(movie.getCatalogActive()));
        return doc;
    }

    private List<MovieResponse> fallback(String query, String genre, String language, int page, int size) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Movie> matches = movieRepository.findByCatalogActiveTrue().stream()
                .filter(movie -> q.isBlank() || contains(movie.getTitle(), q) || contains(movie.getDescription(), q)
                        || contains(movie.getGenre(), q) || contains(movie.getLanguage(), q) || contains(movie.getCast(), q))
                .filter(movie -> genre == null || genre.isBlank() || contains(movie.getGenre(), genre.toLowerCase(Locale.ROOT)))
                .filter(movie -> language == null || language.isBlank() || contains(movie.getLanguage(), language.toLowerCase(Locale.ROOT)))
                .toList();
        if (!matches.isEmpty() || q.isBlank()) {
            return pageAndMap(matches, page, size);
        }
        return fuzzyFallback(query, genre, language, page, size);
    }

    private List<MovieResponse> fuzzyFallback(String query, String genre, String language, int page, int size) {
        String q = normalize(query);
        if (q.isBlank()) return List.of();
        int maxDistance = Math.max(2, Math.min(3, (q.length() + 1) / 2));
        return movieRepository.findByCatalogActiveTrue().stream()
                .filter(movie -> genre == null || genre.isBlank() || contains(movie.getGenre(), genre.toLowerCase(Locale.ROOT)))
                .filter(movie -> language == null || language.isBlank() || contains(movie.getLanguage(), language.toLowerCase(Locale.ROOT)))
                .map(movie -> Map.entry(movie, titleDistance(q, movie.getTitle())))
                .filter(entry -> normalize(entry.getKey().getTitle()).length() >= q.length())
                .filter(entry -> entry.getValue() <= maxDistance)
                .sorted(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .skip((long) Math.max(page, 0) * Math.max(size, 1))
                .limit(Math.max(1, Math.min(size, 50)))
                .toList()
                .stream()
                .map(movieService::toSearchResponse)
                .toList();
    }

    private List<MovieResponse> pageAndMap(List<Movie> movies, int page, int size) {
        return movies.stream().skip((long) Math.max(page, 0) * Math.max(size, 1))
                .limit(Math.max(1, Math.min(size, 50))).map(movieService::toSearchResponse).toList();
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private int titleDistance(String query, String title) {
        String normalizedQuery = normalize(query);
        String normalizedTitle = normalize(title);
        int best = normalizedTitle.contains(normalizedQuery) ? 0 : editDistance(normalizedQuery, normalizedTitle);
        if (title != null) {
            for (String token : title.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
                if (!token.isBlank()) {
                    String normalizedToken = normalize(token);
                    best = Math.min(best, normalizedToken.contains(normalizedQuery)
                            ? 0 : editDistance(normalizedQuery, normalizedToken));
                }
            }
        }
        return best;
    }

    private boolean isLikelyTitleMatch(String query, String title) {
        String normalizedQuery = normalize(query);
        String normalizedTitle = normalize(title);
        if (normalizedQuery.isBlank() || normalizedTitle.contains(normalizedQuery)) return true;
        if (normalizedTitle.length() < normalizedQuery.length()) return false;
        int maxDistance = Math.max(2, Math.min(3, (normalizedQuery.length() + 1) / 2));
        return titleDistance(normalizedQuery, title) <= maxDistance;
    }

    private int editDistance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) previous[j] = j;
        for (int i = 1; i <= left.length(); i++) {
            int[] current = new int[right.length() + 1]; current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + (left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1));
            }
            previous = current;
        }
        return previous[right.length()];
    }

    private List<Map<String, Object>> filters(String genre, String language) {
        List<Map<String, Object>> filters = new ArrayList<>();
        if (genre != null && !genre.isBlank()) filters.add(Map.of("match", Map.of("genre", genre)));
        if (language != null && !language.isBlank()) filters.add(Map.of("match", Map.of("language", language)));
        return filters;
    }

    private boolean contains(String value, String query) { return value != null && value.toLowerCase(Locale.ROOT).contains(query); }
    private String value(String value) { return value == null ? "" : value; }
}
