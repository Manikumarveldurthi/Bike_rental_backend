package com.business.bikerental.security;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.util.List;
import org.junit.jupiter.api.Test;

class JwtServiceTest {
    private static AppProperties props(String secret) {
        return new AppProperties(new AppProperties.Jwt(secret, 15, 14), new AppProperties.Cors(List.of()));
    }

    private final JwtService service = new JwtService(props("unit-test-secret-unit-test-secret-1234"));

    @Test
    void accessTokenRoundTripsSubjectRolesAndType() {
        Claims c = service.parse(service.createAccessToken(42L, List.of("CUSTOMER")));
        assertEquals("42", c.getSubject());
        assertEquals(JwtService.TYPE_ACCESS, c.get("typ", String.class));
        assertEquals(List.of("CUSTOMER"), c.get("roles", List.class));
    }

    @Test
    void refreshTokenIsMarkedAsRefresh() {
        Claims c = service.parse(service.createRefreshToken(7L));
        assertEquals(JwtService.TYPE_REFRESH, c.get("typ", String.class));
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = service.createAccessToken(1L, List.of("ADMIN"));
        assertThrows(JwtException.class, () -> service.parse(token.substring(0, token.length() - 2) + "xx"));
    }

    @Test
    void tokenSignedWithDifferentSecretIsRejected() {
        JwtService other = new JwtService(props("another-secret-another-secret-123456"));
        assertThrows(JwtException.class, () -> service.parse(other.createAccessToken(1L, List.of())));
    }

    @Test
    void shortSecretFailsFast() {
        assertThrows(IllegalStateException.class, () -> new JwtService(props("too-short")));
    }
}
