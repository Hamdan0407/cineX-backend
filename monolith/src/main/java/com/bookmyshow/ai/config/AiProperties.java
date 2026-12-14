package com.bookmyshow.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "cinex.ai")
public class AiProperties {
    private String serviceUrl = "http://localhost:8000";
    private String geminiApiKey = "";
    private int timeoutMs = 5000;
}
