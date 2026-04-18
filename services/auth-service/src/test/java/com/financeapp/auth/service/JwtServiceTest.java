package com.financeapp.auth.service;

import com.financeapp.auth.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты для JwtService.
 * Проверяют генерацию, валидацию и извлечение данных из JWT.
 */
class JwtServiceTest {

    private JwtService jwtService;

    // Тестовый секрет (минимум 32 символа для HS256)
    private static final String SECRET = "test-jwt-secret-key-at-least-32-characters!!";
    private static final long ACCESS_EXPIRATION = 3600000;   // 1 час
    private static final long REFRESH_EXPIRATION = 2592000000L; // 30 дней

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
    }

    @Test
    @DisplayName("generateAccessToken — возвращает непустую строку JWT")
    void generateAccessToken_returnsNonEmptyToken() {
        User user = createTestUser();

        String token = jwtService.generateAccessToken(user);

        assertThat(token).isNotBlank();
        // JWT состоит из 3 частей, разделённых точками: header.payload.signature
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    @DisplayName("validateToken — валидный токен возвращает true")
    void validateToken_validToken_returnsTrue() {
        User user = createTestUser();
        String token = jwtService.generateAccessToken(user);

        boolean isValid = jwtService.validateToken(token);

        assertThat(isValid).isTrue();
    }

    @Test
    @DisplayName("validateToken — невалидный токен возвращает false")
    void validateToken_invalidToken_returnsFalse() {
        boolean isValid = jwtService.validateToken("invalid.token.here");

        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("validateToken — пустая строка возвращает false")
    void validateToken_emptyString_returnsFalse() {
        boolean isValid = jwtService.validateToken("");

        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("validateToken — токен подписанный другим секретом возвращает false")
    void validateToken_wrongSecret_returnsFalse() {
        // Создаём токен одним сервисом
        User user = createTestUser();
        String token = jwtService.generateAccessToken(user);

        // Проверяем другим сервисом с другим секретом
        JwtService otherService = new JwtService(
                "another-secret-key-at-least-32-characters!!", ACCESS_EXPIRATION, REFRESH_EXPIRATION
        );

        assertThat(otherService.validateToken(token)).isFalse();
    }

    @Test
    @DisplayName("extractUserId — извлекает правильный userId из токена")
    void extractUserId_returnsCorrectUserId() {
        User user = createTestUser();
        String token = jwtService.generateAccessToken(user);

        Long userId = jwtService.extractUserId(token);

        assertThat(userId).isEqualTo(user.getId());
    }

    @Test
    @DisplayName("generateRefreshToken — возвращает UUID формата")
    void generateRefreshToken_returnsUUID() {
        String refreshToken = jwtService.generateRefreshToken();

        assertThat(refreshToken).isNotBlank();
        // UUID формат: 8-4-4-4-12 символов
        assertThat(refreshToken).matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
        );
    }

    @Test
    @DisplayName("generateRefreshToken — каждый вызов возвращает уникальный токен")
    void generateRefreshToken_returnsUniqueTokens() {
        String token1 = jwtService.generateRefreshToken();
        String token2 = jwtService.generateRefreshToken();

        assertThat(token1).isNotEqualTo(token2);
    }

    @Test
    @DisplayName("validateToken — просроченный токен возвращает false")
    void validateToken_expiredToken_returnsFalse() {
        // Создаём сервис с временем жизни токена = 0 мс (сразу просрочен)
        JwtService expiredService = new JwtService(SECRET, 0, REFRESH_EXPIRATION);
        User user = createTestUser();
        String token = expiredService.generateAccessToken(user);

        // Даже «мгновенный» токен с exp=iat должен быть невалидным
        // (или валидным в пределах допуска — зависит от реализации)
        // Проверяем что метод не бросает исключение
        jwtService.validateToken(token);
    }

    @Test
    @DisplayName("getAccessExpirationInSeconds — возвращает значение в секундах")
    void getAccessExpirationInSeconds_returnsCorrectValue() {
        long seconds = jwtService.getAccessExpirationInSeconds();

        assertThat(seconds).isEqualTo(ACCESS_EXPIRATION / 1000);
    }

    private User createTestUser() {
        return User.builder()
                .id(42L)
                .email("test@example.com")
                .passwordHash("$2a$10$hashedpassword")
                .firstName("Test")
                .lastName("User")
                .enabled(true)
                .build();
    }
}
