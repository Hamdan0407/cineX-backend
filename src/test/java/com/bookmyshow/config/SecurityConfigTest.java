package com.bookmyshow.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class SecurityConfigTest {
    private SecurityConfig config(String origins) {
        SecurityConfig config = new SecurityConfig(mock(SecurityErrorResponseHandler.class));
        ReflectionTestUtils.setField(config, "allowedOrigins", origins);
        return config;
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*.example.com", "", " , ", "null", "ftp://example.com", "https://example.com/path", "https://user@example.com", "https://example.com?query", "https://example.com#fragment"})
    void rejectsWildcardAndMalformedOrigins(String origins) {
        assertThrows(IllegalArgumentException.class, () -> config(origins).allowedWebOrigins());
    }

    @Test
    void corsUsesTrimmedExactAllowlistAndRejectsLookalikeOrigins() {
        SecurityConfig config = config(" https://cinextickets.in ,http://localhost:5173,https://cinextickets.in ");
        var cors = config.corsConfigurationSource().getCorsConfiguration(new MockHttpServletRequest());
        assertNotNull(cors);
        assertEquals(2, cors.getAllowedOrigins().size());
        assertEquals("https://cinextickets.in", cors.checkOrigin("https://cinextickets.in"));
        assertEquals("http://localhost:5173", cors.checkOrigin("http://localhost:5173"));
        assertNull(cors.checkOrigin("https://cinextickets.in.attacker.example"));
        assertNull(cors.checkOrigin("https://attacker.example"));
        assertNull(cors.checkOrigin("null"));
    }
}
