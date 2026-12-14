package com.bookmyshow.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class BuildVersionController {
    private final String version;

    public BuildVersionController(@Value("${RENDER_GIT_COMMIT:${git.commit.id.abbrev:${CINEX_BUILD_VERSION:${cinex.build-version:unknown}}}}") String version) {
        this.version = version;
    }

    @GetMapping("/api/meta/version")
    public Map<String, String> version() {
        return Map.of("buildVersion", version);
    }
}
