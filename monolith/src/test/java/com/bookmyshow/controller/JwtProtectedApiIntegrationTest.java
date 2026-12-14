package com.bookmyshow.controller;

import com.bookmyshow.support.SignedJwtTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;


import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"cinex.security.public-ops-endpoints=false", "cinex.security.public-docs=false"})
@AutoConfigureMockMvc
class JwtProtectedApiIntegrationTest extends SignedJwtTestSupport {

    @Autowired private MockMvc mockMvc;

    private String userToken() {
        return JWT_FIXTURE.token("clerk-user-phase6", "USER");
    }

    private String adminToken() {
        return JWT_FIXTURE.token("clerk-admin-phase6", "ADMIN");
    }

    @Test
    @DisplayName("Valid USER JWT authenticates protected clerk booking history endpoint")
    void validUserJwtAuthenticatesProtectedEndpoint() throws Exception {
        mockMvc.perform(get("/api/bookings/clerk/{clerkUserId}", "clerk-user-phase6")
                        .header("Authorization", "Bearer " + userToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Valid ADMIN JWT grants access to admin cache endpoint")
    void validAdminJwtGrantsAdminAccess() throws Exception {
        mockMvc.perform(get("/api/cache/stats")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Valid USER JWT cannot access admin cache endpoint")
    void validUserJwtCannotAccessAdminEndpoint() throws Exception {
        mockMvc.perform(get("/api/cache/stats")
                        .header("Authorization", "Bearer " + userToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void productionOperationsAuthenticateSignedAdmin() throws Exception {
        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + userToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }

    @Test
    void productionDocsAuthenticateSignedAdmin() throws Exception {
        mockMvc.perform(get("/v3/api-docs").header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs").header("Authorization", "Bearer " + userToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void unsignedAdminCannotReachAdminEndpoints() throws Exception {
        String token = JWT_FIXTURE.token("attacker").withClaim("role", "ADMIN")
                .sign(com.auth0.jwt.algorithms.Algorithm.none());
        for (String path : new String[]{"/api/cache/stats", "/actuator/metrics", "/v3/api-docs"}) {
            mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void forgedAdminAndWrongPartyAreRejectedWithGenericErrors() throws Exception {
        String forged = com.bookmyshow.support.SignedJwtFixture.sign(
                JWT_FIXTURE.token("attacker").withClaim("role", "ADMIN"),
                com.bookmyshow.support.SignedJwtFixture.newKeyPair());
        mockMvc.perform(get("/api/cache/stats").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid JWT token"));
        String wrongParty = JWT_FIXTURE.sign(JWT_FIXTURE.token("attacker").withClaim("role", "ADMIN")
                .withClaim("azp", "https://attacker.example"));
        mockMvc.perform(get("/api/cache/stats").header("Authorization", "Bearer " + wrongParty))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Missing Authorization header returns standardized 401")
    void missingAuthorizationHeaderReturns401() throws Exception {
        mockMvc.perform(get("/api/bookings/clerk/{clerkUserId}", "clerk-user-phase6"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.status").value(401));
    }
}
