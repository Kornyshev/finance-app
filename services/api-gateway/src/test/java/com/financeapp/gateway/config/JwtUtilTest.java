package com.financeapp.gateway.config;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты для JwtUtil.
 * Проверяют валидацию и извлечение данных из JWT.
 */
class JwtUtilTest {

    private JwtUtil jwtUtil;
    private SecretKey signingKey;

    private static final String SECRET = "test-jwt-secret-key-at-least-32-characters!!";

    @BeforeEach
    void setUp() {
        signingKey = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        // Используем тот же конструктор, что и Spring (String secret)
        jwtUtil = new JwtUtil(SECRET);
    }

    @Test
    @DisplayName("validateToken — валидный токен возвращает true")
    void validateToken_validToken_returnsTrue() {
        String token = createToken(42L, "user@example.com", 3600000);

        assertThat(jwtUtil.validateToken(token)).isTrue();
    }

    @Test
    @DisplayName("validateToken — невалидный токен возвращает false")
    void validateToken_invalidToken_returnsFalse() {
        assertThat(jwtUtil.validateToken("invalid.token.here")).isFalse();
    }

    @Test
    @DisplayName("validateToken — пустая строка возвращает false")
    void validateToken_emptyString_returnsFalse() {
        assertThat(jwtUtil.validateToken("")).isFalse();
    }

    @Test
    @DisplayName("validateToken — токен с другим секретом возвращает false")
    void validateToken_wrongSecret_returnsFalse() {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "another-secret-key-at-least-32-characters!!".getBytes(StandardCharsets.UTF_8));

        String token = Jwts.builder()
                .subject("42")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3600000))
                .signWith(otherKey)
                .compact();

        assertThat(jwtUtil.validateToken(token)).isFalse();
    }

    @Test
    @DisplayName("validateToken — просроченный токен возвращает false")
    void validateToken_expiredToken_returnsFalse() {
        String token = Jwts.builder()
                .subject("42")
                .issuedAt(new Date(System.currentTimeMillis() - 7200000))
                .expiration(new Date(System.currentTimeMillis() - 3600000))
                .signWith(signingKey)
                .compact();

        assertThat(jwtUtil.validateToken(token)).isFalse();
    }

    @Test
    @DisplayName("extractUserId — извлекает правильный userId")
    void extractUserId_returnsCorrectUserId() {
        String token = createToken(42L, "user@example.com", 3600000);

        Long userId = jwtUtil.extractUserId(token);

        assertThat(userId).isEqualTo(42L);
    }

    @Test
    @DisplayName("extractUserId — разные userId корректно извлекаются")
    void extractUserId_differentUsers_returnsCorrectIds() {
        String token1 = createToken(1L, "a@test.com", 3600000);
        String token2 = createToken(999L, "b@test.com", 3600000);

        assertThat(jwtUtil.extractUserId(token1)).isEqualTo(1L);
        assertThat(jwtUtil.extractUserId(token2)).isEqualTo(999L);
    }

    @Test
    @DisplayName("validateToken — JWT формат (3 части через точку)")
    void validateToken_validToken_hasCorrectFormat() {
        String token = createToken(42L, "user@example.com", 3600000);

        assertThat(token.split("\\.")).hasSize(3);
    }

    /**
     * Создаёт JWT-токен с тем же форматом, что и Auth Service.
     * Это гарантирует совместимость: токен сгенерированный Auth Service
     * будет корректно валидироваться Gateway.
     */
    private String createToken(Long userId, String email, long expirationMs) {
        Date now = new Date();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("email", email)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(signingKey)
                .compact();
    }
}
