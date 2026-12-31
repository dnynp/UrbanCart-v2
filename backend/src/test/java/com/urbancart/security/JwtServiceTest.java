package com.urbancart.security;

import com.urbancart.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static String secret(int bytes) {
        byte[] raw = new byte[bytes];
        for (int i = 0; i < bytes; i++) raw[i] = (byte) (i + 1);
        return Base64.getEncoder().encodeToString(raw);
    }

    private static JwtService service(String secretValue, Duration ttl) {
        AppProperties properties = new AppProperties();
        properties.getJwt().setSecret(secretValue);
        properties.getJwt().setIssuer("urbancart-test");
        properties.getJwt().setAccessTokenTtl(ttl);
        JwtService service = new JwtService(properties);
        service.init();
        return service;
    }

    @Test
    void failsFastWhenSecretIsMissing() {
        AppProperties properties = new AppProperties();
        JwtService service = new JwtService(properties);
        assertThatThrownBy(service::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void failsFastWhenSecretIsTooShort() {
        JwtService service = new JwtService(propertiesWithSecret(secret(16)));
        assertThatThrownBy(service::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }

    private static AppProperties propertiesWithSecret(String value) {
        AppProperties properties = new AppProperties();
        properties.getJwt().setSecret(value);
        return properties;
    }

    @Test
    void roundTripsClaimsAndTtl() {
        JwtService service = service(secret(48), Duration.ofMinutes(15));
        UUID userId = UUID.randomUUID();

        String token = service.generateAccessToken(userId, "alex@urbancart.test", "CUSTOMER");
        Claims claims = service.parseAccessToken(token);

        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(claims.get("email", String.class)).isEqualTo("alex@urbancart.test");
        assertThat(claims.get("role", String.class)).isEqualTo("CUSTOMER");
        assertThat(claims.get("type", String.class)).isEqualTo("access");
        assertThat(service.accessTokenTtlSeconds()).isEqualTo(900);
    }

    @Test
    void rejectsTamperedTokens() {
        JwtService service = service(secret(48), Duration.ofMinutes(15));
        String token = service.generateAccessToken(UUID.randomUUID(), "a@b.test", "CUSTOMER");
        String tampered = token.substring(0, token.length() - 4) + "abcd";

        assertThatThrownBy(() -> service.parseAccessToken(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokensSignedWithAnotherSecret() {
        JwtService issuer = service(secret(48), Duration.ofMinutes(15));
        JwtService verifier = service(secret(64), Duration.ofMinutes(15));
        String token = issuer.generateAccessToken(UUID.randomUUID(), "a@b.test", "CUSTOMER");

        assertThatThrownBy(() -> verifier.parseAccessToken(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredTokens() {
        JwtService service = service(secret(48), Duration.ofSeconds(-1));
        String token = service.generateAccessToken(UUID.randomUUID(), "a@b.test", "CUSTOMER");

        assertThatThrownBy(() -> service.parseAccessToken(token)).isInstanceOf(JwtException.class);
    }
}
