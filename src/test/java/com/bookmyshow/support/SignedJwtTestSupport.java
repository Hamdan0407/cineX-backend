package com.bookmyshow.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Shared server lives as long as Spring's cached test contexts. */
public abstract class SignedJwtTestSupport extends ShowInventoryTestSupport {
    protected static final SignedJwtFixture JWT_FIXTURE = new SignedJwtFixture();

    @DynamicPropertySource
    static void clerkProperties(DynamicPropertyRegistry registry) {
        registry.add("clerk.issuer", () -> SignedJwtFixture.ISSUER);
        registry.add("clerk.jwks-url", JWT_FIXTURE::jwksUrl);
        registry.add("clerk.authorized-parties", () -> "https://cinextickets.in");
        registry.add("clerk.audience", () -> "");
    }
}
