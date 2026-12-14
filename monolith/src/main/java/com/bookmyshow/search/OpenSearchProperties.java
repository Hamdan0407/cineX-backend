package com.bookmyshow.search;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Data
@ConfigurationProperties(prefix = "cinex.search.opensearch")
public class OpenSearchProperties {
    private boolean enabled = false;
    private String url = "http://localhost:9200";
    private String username = "";
    private String password = "";
    private String indexAlias = "cinex-movies";
    private String indexPrefix = "cinex-movies-v";
    private Duration connectionTimeout = Duration.ofSeconds(2);
    private Duration socketTimeout = Duration.ofSeconds(3);
}
