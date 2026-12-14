package com.bookmyshow.support;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Real RSA signatures and an ephemeral loopback JWKS endpoint; no production auth overrides. */
public final class SignedJwtFixture implements AutoCloseable {
    public static final String ISSUER = "https://test.clerk.dev";
    public static final String KEY_ID = "test-rsa-1";
    private final HttpServer server;
    private final KeyPair keyPair;
    private volatile byte[] jwks;
    private volatile int status = 200;
    private final AtomicInteger requests = new AtomicInteger();

    public SignedJwtFixture() {
        try {
            keyPair = newKeyPair();
            publish(KEY_ID, keyPair);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/jwks", exchange -> {
                requests.incrementAndGet();
                byte[] body = jwks;
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
                finally { exchange.close(); }
            });
            server.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static KeyPair newKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public void publish(String kid, KeyPair pair) throws IOException {
        RSAPublicKey key = (RSAPublicKey) pair.getPublic();
        jwks = new ObjectMapper().writeValueAsBytes(Map.of("keys", List.of(Map.of(
                "kty", "RSA", "alg", "RS256", "use", "sig", "kid", kid,
                "n", unsigned(key.getModulus()), "e", unsigned(key.getPublicExponent())))));
    }

    private static String unsigned(BigInteger integer) {
        byte[] bytes = integer.toByteArray();
        if (bytes[0] == 0) bytes = Arrays.copyOfRange(bytes, 1, bytes.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String jwksUrl() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks"; }
    public int requestCount() { return requests.get(); }
    public void unavailable() { status = 503; }
    public JWTCreator.Builder token(String subject) {
        return JWT.create().withKeyId(KEY_ID).withIssuer(ISSUER).withSubject(subject)
                .withClaim("azp", "https://cinextickets.in")
                .withExpiresAt(Date.from(Instant.now().plusSeconds(300)));
    }
    public String sign(JWTCreator.Builder token) { return sign(token, keyPair); }
    public String token(String subject, String role) { return sign(token(subject).withClaim("role", role)); }
    public static String sign(JWTCreator.Builder token, KeyPair pair) {
        return token.sign(Algorithm.RSA256((RSAPublicKey) pair.getPublic(), (RSAPrivateKey) pair.getPrivate()));
    }
    @Override public void close() { server.stop(0); }
}
