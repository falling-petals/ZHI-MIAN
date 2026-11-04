package com.qtech.zhimian.auth.security;

import io.jsonwebtoken.Jwts;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-only-jwt-secret-with-at-least-32-bytes";

    @Test
    void tokenContainsOnlyUserClaimsAndExpiresWithin24Hours() {
        JwtService jwtService = new JwtService(TEST_SECRET);
        long before = System.currentTimeMillis();

        String token = jwtService.createToken(7L, "alice");

        var claims = Jwts.parser().verifyWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(TEST_SECRET.getBytes()))
                .build().parseSignedClaims(token).getPayload();
        assertEquals(7L, claims.get("userId", Long.class));
        assertEquals("alice", claims.get("username", String.class));
        assertEquals(Map.of("userId", 7, "username", "alice"), Map.of(
                "userId", claims.get("userId"), "username", claims.get("username")));
        assertTrue(claims.getExpiration().getTime() <= before + 24 * 60 * 60 * 1000L + 1_000);
        assertTrue(claims.getExpiration().getTime() >= before + 24 * 60 * 60 * 1000L - 1_000);
        assertFalse(claims.containsKey("password"));
    }

    @Test
    void missingSecretUsesRandomKeyForLocalProfile() {
        Environment environment = environmentWithProfiles("local");

        assertDoesNotThrow(() -> new JwtService(environment));
    }

    @Test
    void missingSecretUsesRandomKeyForTestProfile() {
        Environment environment = environmentWithProfiles("test");

        assertDoesNotThrow(() -> new JwtService(environment));
    }

    @Test
    void missingSecretRejectsDefaultProfile() {
        Environment environment = environmentWithProfiles();

        assertThrows(IllegalStateException.class, () -> new JwtService(environment));
    }

    @Test
    void missingSecretRejectsProdProfile() {
        Environment environment = environmentWithProfiles("prod");

        assertThrows(IllegalStateException.class, () -> new JwtService(environment));
    }

    @Test
    void missingSecretRejectsMixedProdAndLocalProfiles() {
        Environment environment = environmentWithProfiles("prod", "local");

        assertThrows(IllegalStateException.class, () -> new JwtService(environment));
    }

    @Test
    void configuredSecretWorksWithoutLocalOrTestProfile() {
        Environment environment = mock(Environment.class);
        given(environment.getProperty("ZHIMIAN_JWT_SECRET", "")).willReturn(TEST_SECRET);
        given(environment.getActiveProfiles()).willReturn(new String[0]);

        assertDoesNotThrow(() -> new JwtService(environment));
    }

    private Environment environmentWithProfiles(String... profiles) {
        Environment environment = mock(Environment.class);
        given(environment.getProperty("ZHIMIAN_JWT_SECRET", "")).willReturn("");
        given(environment.getActiveProfiles()).willReturn(profiles);
        return environment;
    }
}
