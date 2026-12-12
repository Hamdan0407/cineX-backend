package com.bookmyshow.filter;

import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.bookmyshow.config.SecurityErrorResponseHandler;
import com.bookmyshow.support.SignedJwtFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ClerkJwtAuthenticationFilterTest {
    private SignedJwtFixture fixture;
    private ClerkJwtAuthenticationFilter filter;

    @BeforeEach void setUp() {
        fixture = new SignedJwtFixture();
        filter = new ClerkJwtAuthenticationFilter(mock(SecurityErrorResponseHandler.class));
        ReflectionTestUtils.setField(filter, "issuer", SignedJwtFixture.ISSUER);
        ReflectionTestUtils.setField(filter, "jwksUrl", fixture.jwksUrl());
    }

    @AfterEach void tearDown() { fixture.close(); SecurityContextHolder.clearContext(); org.slf4j.MDC.clear(); }

    @Test void signedUserAndAdminAuthorities() {
        var user = filter.authenticate(fixture.token("user-1", "USER"));
        assertThat(user.getName()).isEqualTo("user-1");
        assertThat(user.getAuthorities()).extracting("authority").containsExactly("ROLE_USER");
        var admin = filter.authenticate(fixture.token("admin-1", "ADMIN"));
        assertThat(admin.getAuthorities()).extracting("authority").containsExactly("ROLE_ADMIN", "ROLE_USER");
        assertThat(fixture.requestCount()).isEqualTo(1);
    }

    @Test void rejectsUnsignedAndHmacEvenForFormerMagicIssuer() {
        assertThatThrownBy(() -> filter.authenticate(fixture.token("user").sign(Algorithm.none())))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.token("user").sign(Algorithm.HMAC256("secret"))))
                .isInstanceOf(BadCredentialsException.class);
        assertThat(fixture.requestCount()).isZero();
    }

    @Test void rejectsExpiredAndMissingExpiry() {
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user")
                .withExpiresAt(Date.from(Instant.now().minusSeconds(60))))))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withExpiresAt((Date) null))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test void rejectsInvalidSignature() {
        String forged = SignedJwtFixture.sign(fixture.token("admin").withClaim("role", "ADMIN"),
                SignedJwtFixture.newKeyPair());
        assertThatThrownBy(() -> filter.authenticate(forged)).isInstanceOf(JWTVerificationException.class);
    }

    @Test void rejectsWrongIssuerAndFutureNotBefore() {
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withIssuer("https://attacker.example"))))
                .isInstanceOf(JWTVerificationException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user")
                .withNotBefore(Date.from(Instant.now().plusSeconds(120)))))).isInstanceOf(JWTVerificationException.class);
    }

    @Test void rejectsMissingSubjectKidAndUnknownKid() {
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token(" "))))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withKeyId(null))))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withKeyId("unknown"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test void optionalAudienceRequiresExactMembershipWhenConfigured() {
        ReflectionTestUtils.setField(filter, "audience", "cinex-api");
        assertThat(filter.authenticate(fixture.sign(fixture.token("user").withAudience("another", "cinex-api"))).isAuthenticated()).isTrue();
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user"))))
                .isInstanceOf(JWTVerificationException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withAudience("cinex-api.evil"))))
                .isInstanceOf(JWTVerificationException.class);
    }

    @Test void optionalAuthorizedPartiesRequiresExactAzpWhenConfigured() {
        ReflectionTestUtils.setField(filter, "authorizedParties", " https://cinextickets.in, https://www.cinextickets.in ");
        for (String party : new String[]{"https://cinextickets.in", "https://www.cinextickets.in"}) {
            assertThat(filter.authenticate(fixture.sign(fixture.token("user").withClaim("azp", party))).isAuthenticated()).isTrue();
        }
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withClaim("azp", (String) null))))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user")
                .withClaim("azp", "https://cinextickets.in.attacker.example"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test void missingAndMalformedConfigurationNeverDisableVerification() {
        ReflectionTestUtils.setField(filter, "jwksUrl", "");
        assertThatThrownBy(() -> filter.authenticate(fixture.token("user", "USER"))).isInstanceOf(IllegalStateException.class);
        ReflectionTestUtils.setField(filter, "jwksUrl", "not-a-url");
        assertThatThrownBy(() -> filter.authenticate(fixture.token("user", "USER"))).isInstanceOf(IllegalStateException.class);
        ReflectionTestUtils.setField(filter, "jwksUrl", fixture.jwksUrl());
        ReflectionTestUtils.setField(filter, "issuer", "");
        assertThatThrownBy(() -> filter.authenticate(fixture.token("user", "USER"))).isInstanceOf(IllegalStateException.class);
    }

    @Test void rotatesOnNewKidAndRetainsCachedKeyDuringOutage() throws Exception {
        String original = fixture.token("user", "USER");
        filter.authenticate(original);
        var rotated = SignedJwtFixture.newKeyPair();
        fixture.publish("rotated", rotated);
        String next = SignedJwtFixture.sign(fixture.token("user").withKeyId("rotated"), rotated);
        filter.authenticate(next);
        assertThat(fixture.requestCount()).isEqualTo(2);
        fixture.unavailable();
        filter.authenticate(original);
        filter.authenticate(next);
        assertThat(fixture.requestCount()).isEqualTo(2);
        assertThatThrownBy(() -> filter.authenticate(fixture.sign(fixture.token("user").withKeyId("missing"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test void unknownKidTrafficIsRateLimited() {
        for (int i = 0; i < 12; i++) {
            String token = fixture.sign(fixture.token("user").withKeyId("unknown-" + i));
            assertThatThrownBy(() -> filter.authenticate(token)).isInstanceOf(BadCredentialsException.class);
        }
        assertThat(fixture.requestCount()).isEqualTo(10);
    }

    @Test void operationsDocsAndNestedRoutesAuthenticateRatherThanSkip() throws Exception {
        for (String path : new String[]{"/actuator/env", "/actuator/health/admin", "/swagger-ui/index.html",
                "/v3/api-docs", "/ws/admin", "/api/movies/admin", "/api/cities/admin", "/api/auth/admin"}) {
            SecurityContextHolder.clearContext();
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            request.addHeader("Authorization", "Bearer " + fixture.token("admin", "ADMIN"));
            AtomicBoolean called = new AtomicBoolean();
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> called.set(true));
            assertThat(called).as(path).isTrue();
            assertThat(SecurityContextHolder.getContext().getAuthentication()).as(path).isNotNull();
            assertThat(request.getAttribute("authenticatedClerkUserId")).isEqualTo("admin");
        }
    }
}
