package com.financeapp.auth.service;

import com.financeapp.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * Сервис для работы с JWT-токенами.
 * Генерирует access-токены (подписанные HMAC-SHA256) и refresh-токены (UUID).
 *
 * Access token содержит: sub=userId, email. Валиден 1 час.
 * Refresh token — случайный UUID, хранится в БД. Валиден 30 дней.
 */
@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long accessExpiration;
    private final long refreshExpiration;

    public JwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-expiration}") long accessExpiration,
            @Value("${jwt.refresh-expiration}") long refreshExpiration
    ) {
        // Создаём ключ из строки secret. Минимум 256 бит (32 символа) для HS256
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessExpiration = accessExpiration;
        this.refreshExpiration = refreshExpiration;
    }

    /**
     * Генерация JWT access-токена.
     * Payload: sub=userId, email=user.email, iat, exp
     */
    public String generateAccessToken(User user) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + accessExpiration);

        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    /**
     * Генерация refresh-токена — случайный UUID.
     * Сам по себе не содержит данных, валидируется через БД.
     */
    public String generateRefreshToken() {
        return UUID.randomUUID().toString();
    }

    /**
     * Валидация JWT: проверка подписи и срока действия.
     */
    public boolean validateToken(String token) {
        try {
            Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Извлечение userId (claim "sub") из JWT.
     */
    public Long extractUserId(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return Long.parseLong(claims.getSubject());
    }

    /**
     * Время жизни access-токена в секундах (для поля expiresIn в ответе).
     */
    public long getAccessExpirationInSeconds() {
        return accessExpiration / 1000;
    }

    /**
     * Время жизни refresh-токена в миллисекундах.
     */
    public long getRefreshExpirationMs() {
        return refreshExpiration;
    }
}
