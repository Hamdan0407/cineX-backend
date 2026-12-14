package com.bookmyshow.controller;

import com.bookmyshow.dto.SeatSelectRequestDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
public class SeatWebSocketControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("Verify REST endpoints for live seat locking and held seat retrieval")
    void testSeatLockingRestEndpoints() throws Exception {
        SeatSelectRequestDto lockRequest = SeatSelectRequestDto.builder()
                .showId(501L)
                .seatIds(List.of(99L, 100L))
                .userId("clerk-test-user")
                .action("SELECT")
                .build();

        // 1. Lock seats via REST
        mockMvc.perform(post("/api/shows/501/seats/lock").with(user("clerk-test-user"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(lockRequest)))
                .andExpect(status().isOk())
                .andExpect(content().string("true"));

        // 2. Try to lock same seats with a different user -> should return 409 Conflict
        SeatSelectRequestDto duplicateRequest = SeatSelectRequestDto.builder()
                .showId(501L)
                .seatIds(List.of(100L))
                .userId("another-user")
                .action("SELECT")
                .build();

        mockMvc.perform(post("/api/shows/501/seats/lock").with(user("another-user"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicateRequest)))
                .andExpect(status().isConflict())
                .andExpect(content().string("false"));

        // 3. Get held seats for the show
        mockMvc.perform(get("/api/shows/501/seats/held"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2));

        // 4. Release seats via REST
        mockMvc.perform(delete("/api/shows/501/seats/lock").with(user("clerk-test-user"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(lockRequest)))
                .andExpect(status().isOk());
    }
    @Test
    void seatMutationsRequireAuthenticationEvenWithTestIssuerConfigured() throws Exception {
        String body = "{\"seatIds\":[99],\"userId\":\"spoofed-owner\",\"action\":\"SELECT\"}";
        mockMvc.perform(post("/api/shows/502/seats/lock").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/shows/502/seats/lock").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bodyCannotImpersonateSeatOwnerOrReleaseForeignHolds() throws Exception {
        String body = "{\"seatIds\":[99],\"userId\":\"victim\",\"action\":\"SELECT\"}";
        mockMvc.perform(post("/api/shows/503/seats/lock").with(user("victim"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/shows/503/seats/lock").with(user("attacker"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(post("/api/shows/503/seats/lock").with(user("attacker"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mockMvc.perform(delete("/api/shows/503/seats/lock").with(user("victim"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(post("/api/shows/503/seats/lock").with(user("attacker"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/shows/503/seats/lock").with(user("attacker"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    @Test
    void seatMutationsRequireUserOrAdminRole() throws Exception {
        String body = "{\"seatIds\":[99],\"action\":\"SELECT\"}";
        mockMvc.perform(post("/api/shows/504/seats/lock").with(user("auditor").roles("AUDITOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/shows/504/seats/lock").with(user("auditor").roles("AUDITOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }

    @Test
    void sockJsHandshakeAllowsConfiguredOriginAndRejectsUntrustedOrigin() throws Exception {
        mockMvc.perform(get("/ws/seats/info").header("Origin", "https://cinextickets.in"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://cinextickets.in"));
        mockMvc.perform(get("/ws/seats/info").header("Origin", "https://attacker.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}