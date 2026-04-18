package com.financeapp.auth.service;

import com.financeapp.auth.dto.*;
import com.financeapp.auth.entity.RefreshToken;
import com.financeapp.auth.entity.User;
import com.financeapp.auth.exception.EmailAlreadyExistsException;
import com.financeapp.auth.exception.InvalidCredentialsException;
import com.financeapp.auth.exception.InvalidTokenException;
import com.financeapp.auth.exception.UserNotFoundException;
import com.financeapp.auth.repository.RefreshTokenRepository;
import com.financeapp.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Сервис аутентификации.
 * Реализует регистрацию, логин, обновление токена и получение текущего пользователя.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;

    /**
     * Регистрация нового пользователя.
     * 1. Проверяем уникальность email
     * 2. Хешируем пароль (BCrypt)
     * 3. Сохраняем пользователя
     * 4. Генерируем и возвращаем токены
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new EmailAlreadyExistsException(request.getEmail());
        }

        User user = User.builder()
                .email(request.getEmail())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .build();

        user = userRepository.save(user);

        return generateTokens(user);
    }

    /**
     * Логин пользователя.
     * 1. Ищем пользователя по email
     * 2. Проверяем пароль через BCrypt
     * 3. Отзываем старые refresh-токены
     * 4. Генерируем новые токены
     */
    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        // Отзываем все предыдущие refresh-токены пользователя
        refreshTokenRepository.revokeAllByUserId(user.getId());

        return generateTokens(user);
    }

    /**
     * Обновление access-токена по refresh-токену.
     * 1. Ищем refresh-токен в БД (не отозванный)
     * 2. Проверяем срок действия
     * 3. Отзываем старый refresh-токен
     * 4. Генерируем новую пару токенов (token rotation)
     */
    @Transactional
    public AuthResponse refreshToken(String refreshTokenValue) {
        RefreshToken refreshToken = refreshTokenRepository
                .findByTokenAndRevokedFalse(refreshTokenValue)
                .orElseThrow(() -> new InvalidTokenException("Refresh token невалиден или отозван"));

        if (refreshToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            // Просроченный токен — отзываем и возвращаем ошибку
            refreshToken.setRevoked(true);
            refreshTokenRepository.save(refreshToken);
            throw new InvalidTokenException("Refresh token просрочен");
        }

        // Отзываем текущий refresh-токен (token rotation для безопасности)
        refreshToken.setRevoked(true);
        refreshTokenRepository.save(refreshToken);

        User user = userRepository.findById(refreshToken.getUserId())
                .orElseThrow(() -> new UserNotFoundException(refreshToken.getUserId()));

        return generateTokens(user);
    }

    /**
     * Получение информации о текущем пользователе по userId из JWT.
     */
    public UserResponse getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));

        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .createdAt(user.getCreatedAt())
                .build();
    }

    /**
     * Генерация пары токенов (access + refresh) и сохранение refresh в БД.
     */
    private AuthResponse generateTokens(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        String refreshTokenValue = jwtService.generateRefreshToken();

        RefreshToken refreshToken = RefreshToken.builder()
                .userId(user.getId())
                .token(refreshTokenValue)
                .expiresAt(LocalDateTime.now().plusSeconds(jwtService.getRefreshExpirationMs() / 1000))
                .build();

        refreshTokenRepository.save(refreshToken);

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshTokenValue)
                .expiresIn(jwtService.getAccessExpirationInSeconds())
                .build();
    }
}
