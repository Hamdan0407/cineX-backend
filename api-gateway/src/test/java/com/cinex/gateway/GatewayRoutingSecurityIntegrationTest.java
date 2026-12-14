package com.cinex.gateway;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import tools.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.netty.DisposableServer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "cinex.gateway.rate-limit.enabled=false",
                "spring.cloud.gateway.server.webflux.httpclient.response-timeout=700ms",
                "management.otlp.tracing.endpoint=http://localhost:4318/v1/traces"
        })
class GatewayRoutingSecurityIntegrationTest {
    private static HttpServer backend;
    private static HttpServer jwksServer;
    private static DisposableServer websocketBackend;
    private static KeyPair keyPair;
    private static String issuer;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    private int gatewayPort;

    private WebTestClient client;

    @BeforeEach
    void createClient() {
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + gatewayPort).build();
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        startStubs();
        registry.add("MONOLITH_HTTP_URI", () -> "http://127.0.0.1:" + backend.getAddress().getPort());
        registry.add("MONOLITH_WS_URI", () -> "ws://127.0.0.1:" + websocketBackend.port());
        registry.add("CLERK_ISSUER", () -> issuer);
        registry.add("CLERK_JWKS_URL", () -> "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks");
        registry.add("CLERK_AUDIENCE", () -> "cinex-gateway-test");
        registry.add("CLERK_AUTHORIZED_PARTIES", () -> "http://localhost:5173");
    }

    @BeforeAll
    static void startStubs() {
        if (backend != null) return;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            keyPair = generator.generateKeyPair();
            issuer = "http://127.0.0.1:" + reservePort();

            jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String jwks = new JWKSet(new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .keyID("cinex-test-key").algorithm(JWSAlgorithm.RS256).build()).toString();
            jwksServer.createContext("/jwks", exchange -> write(exchange, 200, jwks, "application/json"));
            jwksServer.start();

            backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            backend.createContext("/", GatewayRoutingSecurityIntegrationTest::handleBackend);
            backend.start();
            websocketBackend = reactor.netty.http.server.HttpServer.create().host("127.0.0.1").port(0)
                    .route(routes -> routes.ws("/ws/**", (in, out) -> out.sendString(in.receive().asString())))
                    .bindNow();
        } catch (Exception error) {
            throw new IllegalStateException("Unable to start isolated gateway test stubs", error);
        }
    }

    @AfterAll
    static void stopStubs() {
        if (backend != null) backend.stop(0);
        if (jwksServer != null) jwksServer.stop(0);
        if (websocketBackend != null) websocketBackend.disposeNow();
    }

    @Test
    void publicMovieRouteForwardsPathQueryAndResponseHeaders() {
        client.get().uri("/api/movies?city=Chennai&language=Tamil")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Monolith-Response", "present")
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/movies")
                .jsonPath("$.query").isEqualTo("city=Chennai&language=Tamil")
                .jsonPath("$.method").isEqualTo("GET");
    }

    @Test
    void publicTheatreAndShowtimeRoutesReachTheMonolith() {
        client.get().uri("/api/theatres?city=Chennai")
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.path").isEqualTo("/api/theatres");
        client.get().uri("/api/shows?movieId=movie-1&city=Chennai")
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.query").isEqualTo("movieId=movie-1&city=Chennai");
    }

    @Test
    void paymentAndWalletRoutesRequireAndForwardUserAuthentication() throws Exception {
        client.get().uri("/api/payments/orders")
                .exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/wallet/balance")
                .exchange().expectStatus().isUnauthorized();

        String token = validUserToken();
        client.get().uri("/api/payments/orders")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.authorizationForwarded").isEqualTo(true);
        client.get().uri("/api/wallet/balance")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.authorizationForwarded").isEqualTo(true);
    }

    @Test
    void gatewayPreservesRepresentativeFrontendResponseBody() throws Exception {
        String direct = java.net.http.HttpClient.newHttpClient().send(
                java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + backend.getAddress().getPort()
                        + "/api/movies?city=Chennai&language=Tamil")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()).body();
        String throughGateway = client.get().uri("/api/movies?city=Chennai&language=Tamil")
                .exchange().expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody();
        org.junit.jupiter.api.Assertions.assertEquals(direct, throughGateway);
    }

    @Test
    void protectedBookingRejectsMissingAndForgedIdentityHeaders() {
        client.post().uri("/api/bookings").header("X-Clerk-User-Id", "user_forged")
                .bodyValue("{}")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void validatesClerkSignatureClaimsAndForwardsBearerTokenToMonolith() throws Exception {
        String token = token("user_123", "user", issuer, "cinex-gateway-test", "http://localhost:5173", Instant.now().plusSeconds(600));
        client.get().uri("/api/bookings/user/user_123")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.authorizationForwarded").isEqualTo(true)
                .jsonPath("$.identityHeader").isEmpty();

        client.get().uri("/api/bookings")
                .headers(headers -> headers.setBearerAuth("not-a-jwt"))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsExpiredWrongIssuerAudienceAndAuthorizedParty() throws Exception {
        assertRejected(token("u", "user", issuer, "cinex-gateway-test", "http://localhost:5173", Instant.now().minusSeconds(10)));
        assertRejected(token("u", "user", "https://wrong-issuer.invalid", "cinex-gateway-test", "http://localhost:5173", Instant.now().plusSeconds(600)));
        assertRejected(token("u", "user", issuer, "wrong-audience", "http://localhost:5173", Instant.now().plusSeconds(600)));
        assertRejected(token("u", "user", issuer, "cinex-gateway-test", "https://untrusted.invalid", Instant.now().plusSeconds(600)));
    }

    @Test
    void adminEndpointsRequireAdminClaimAndUserEndpointsAllowUser() throws Exception {
        String userToken = token("user_123", "user", issuer, "cinex-gateway-test", "http://localhost:5173", Instant.now().plusSeconds(600));
        client.get().uri("/api/admin/dashboard")
                .headers(headers -> headers.setBearerAuth(userToken))
                .exchange().expectStatus().isForbidden();

        String adminToken = token("user_admin", "ADMIN", issuer, "cinex-gateway-test", "http://localhost:5173", Instant.now().plusSeconds(600));
        client.get().uri("/api/admin/dashboard")
                .headers(headers -> headers.setBearerAuth(adminToken))
                .exchange().expectStatus().isOk();
    }

    @Test
    void webhookAndCorsPreflightRemainPublic() {
        client.post().uri("/api/payments/webhook").bodyValue("{}")
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.path").isEqualTo("/api/payments/webhook");

        client.options().uri("/api/bookings")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:5173");
    }

    @Test
    void upstreamTimeoutUsesStructuredGatewayTimeout() throws Exception {
        String token = validUserToken();
        client.get().uri("/api/slow")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange()
                .expectStatus().isEqualTo(504)
                .expectBody(String.class).value(body -> assertTrue(body.contains("\"code\":\"UPSTREAM_TIMEOUT\""), body));
    }

    @Test
    void upstreamDisconnectReturnsStructuredUnavailable() throws Exception {
        String token = validUserToken();
        client.get().uri("/api/drop")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectBody().jsonPath("$.code").isEqualTo("UPSTREAM_UNAVAILABLE");
    }

    @Test
    void websocketHandshakeAndStompFrameReachConfiguredMonolithPort() throws Exception {
        EchoListener listener = new EchoListener();
        java.net.http.WebSocket socket = java.net.http.HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(java.net.URI.create("ws://localhost:" + gatewayPort + "/ws/seats"), listener)
                .get(5, TimeUnit.SECONDS);
        String stompConnect = "CONNECT\naccept-version:1.2\n\n\u0000";
        socket.sendText(stompConnect, true).get(5, TimeUnit.SECONDS);
        assertTrue(listener.echoed.get(5, TimeUnit.SECONDS).contains("CONNECT"));
        socket.sendClose(java.net.http.WebSocket.NORMAL_CLOSURE, "test").get(5, TimeUnit.SECONDS);
        assertTrue(socket.isOutputClosed());
    }

    private void assertRejected(String token) {
        client.get().uri("/api/bookings")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isUnauthorized();
    }

    private String validUserToken() throws JOSEException {
        return token("user_123", "user", issuer, "cinex-gateway-test", "http://localhost:5173", Instant.now().plusSeconds(600));
    }

    private static String token(String subject, String role, String tokenIssuer, String audience, String azp, Instant expiresAt) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(tokenIssuer).subject(subject).issueTime(java.util.Date.from(now.minusSeconds(1)))
                .notBeforeTime(java.util.Date.from(now.minusSeconds(1))).expirationTime(java.util.Date.from(expiresAt))
                .audience(audience).claim("azp", azp).claim("role", role).build();
        SignedJWT signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("cinex-test-key").build(), claims);
        signed.sign(new RSASSASigner(keyPair.getPrivate()));
        return signed.serialize();
    }

    private static int reservePort() throws IOException {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private static void handleBackend(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/api/slow")) {
            try { Thread.sleep(2500); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }
        if (path.equals("/api/drop")) { exchange.close(); return; }
        String identity = exchange.getRequestHeaders().getFirst("X-Clerk-User-Id");
        String response = "{\"path\":\"" + escape(path) + "\",\"query\":\""
                + escape(exchange.getRequestURI().getRawQuery() == null ? "" : exchange.getRequestURI().getRawQuery())
                + "\",\"method\":\"" + escape(exchange.getRequestMethod())
                + "\",\"authorizationForwarded\":" + (exchange.getRequestHeaders().getFirst("Authorization") != null)
                + ",\"identityHeader\":" + (identity == null ? "null" : "\"" + escape(identity) + "\"") + "}";
        write(exchange, 200, response, "application/json");
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }

    private static void write(HttpExchange exchange, int status, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        if (exchange.getRequestURI().getPath().startsWith("/api/")) exchange.getResponseHeaders().set("X-Monolith-Response", "present");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }

    private static final class EchoListener implements java.net.http.WebSocket.Listener {
        private final CompletableFuture<String> echoed = new CompletableFuture<>();
        @Override public void onOpen(java.net.http.WebSocket webSocket) { webSocket.request(1); }
        @Override public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket webSocket, CharSequence data, boolean last) {
            if (last) echoed.complete(data.toString());
            webSocket.request(1); return CompletableFuture.completedFuture(null);
        }
    }
}
