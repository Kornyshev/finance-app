package com.financeapp.auth.service;

import com.financeapp.auth.dto.AuthResponse;
import com.financeapp.auth.dto.LoginRequest;
import com.financeapp.auth.dto.RegisterRequest;
import com.financeapp.auth.dto.UserResponse;
import com.financeapp.auth.entity.RefreshToken;
import com.financeapp.auth.entity.User;
import com.financeapp.auth.exception.EmailAlreadyExistsException;
import com.financeapp.auth.exception.InvalidCredentialsException;
import com.financeapp.auth.exception.InvalidTokenException;
import com.financeapp.auth.exception.UserNotFoundException;
import com.financeapp.auth.repository.RefreshTokenRepository;
import com.financeapp.auth.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для AuthService.
 * Используем Mockito для изоляции от БД и других зависимостей.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private JwtService jwtService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AuthService authService;

    // ==================== register ====================

    @Test
    @DisplayName("register — успешная регистрация возвращает токены")
    void register_success_returnsTokens() {
        RegisterRequest request = RegisterRequest.builder()
                .email("new@example.com")
                .password("password123")
                .firstName("John")
                .lastName("Doe")
                .build();

        when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("$2a$10$hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(1L);
            return user;
        });
        when(jwtService.generateAccessToken(any(User.class))).thenReturn("access-token");
        when(jwtService.generateRefreshToken()).thenReturn("refresh-token-uuid");
        when(jwtService.getAccessExpirationInSeconds()).thenReturn(3600L);
        when(jwtService.getRefreshExpirationMs()).thenReturn(2592000000L);
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));

        AuthResponse response = authService.register(request);

        assertThat(response.getAccessToken()).isEqualTo("access-token");
        assertThat(response.getRefreshToken()).isEqualTo("refresh-token-uuid");
        assertThat(response.getExpiresIn()).isEqualTo(3600L);
        verify(userRepository).save(any(User.class));
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    @DisplayName("register — дублирующийся email бросает EmailAlreadyExistsException")
    void register_duplicateEmail_throwsException() {
        RegisterRequest request = RegisterRequest.builder()
                .email("existing@example.com")
                .password("password123")
                .build();

        when(userRepository.existsByEmail("existing@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(EmailAlreadyExistsException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("register — пароль хешируется BCrypt-ом перед сохранением")
    void register_passwordIsHashed() {
        RegisterRequest request = RegisterRequest.builder()
                .email("user@example.com")
                .password("plaintext")
                .build();

        when(userRepository.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode("plaintext")).thenReturn("$2a$10$bcrypt-hash");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(1L);
            return user;
        });
        when(jwtService.generateAccessToken(any())).thenReturn("token");
        when(jwtService.generateRefreshToken()).thenReturn("refresh");
        when(jwtService.getAccessExpirationInSeconds()).thenReturn(3600L);
        when(jwtService.getRefreshExpirationMs()).thenReturn(2592000000L);
        when(refreshTokenRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        authService.register(request);

        // Проверяем, что сохранённый пользователь имеет хешированный пароль
        verify(userRepository).save(argThat(user ->
                user.getPasswordHash().equals("$2a$10$bcrypt-hash")
        ));
    }

    // ==================== login ====================

    @Test
    @DisplayName("login — успешный логин возвращает токены")
    void login_success_returnsTokens() {
        LoginRequest request = LoginRequest.builder()
                .email("user@example.com")
                .password("password123")
                .build();

        User user = createTestUser();
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password123", user.getPasswordHash())).thenReturn(true);
        when(jwtService.generateAccessToken(user)).thenReturn("new-access");
        when(jwtService.generateRefreshToken()).thenReturn("new-refresh");
        when(jwtService.getAccessExpirationInSeconds()).thenReturn(3600L);
        when(jwtService.getRefreshExpirationMs()).thenReturn(2592000000L);
        when(refreshTokenRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        AuthResponse response = authService.login(request);

        assertThat(response.getAccessToken()).isEqualTo("new-access");
        // При логине старые refresh-токены должны быть отозваны
        verify(refreshTokenRepository).revokeAllByUserId(user.getId());
    }

    @Test
    @DisplayName("login — несуществующий email бросает InvalidCredentialsException")
    void login_wrongEmail_throwsException() {
        LoginRequest request = LoginRequest.builder()
                .email("nonexistent@example.com")
                .password("password")
                .build();

        when(userRepository.findByEmail("nonexistent@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    @DisplayName("login — неверный пароль бросает InvalidCredentialsException")
    void login_wrongPassword_throwsException() {
        LoginRequest request = LoginRequest.builder()
                .email("user@example.com")
                .password("wrongpassword")
                .build();

        User user = createTestUser();
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongpassword", user.getPasswordHash())).thenReturn(false);

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    // ==================== refreshToken ====================

    @Test
    @DisplayName("refreshToken — валидный refresh-токен возвращает новую пару токенов")
    void refreshToken_validToken_returnsNewTokens() {
        RefreshToken storedToken = RefreshToken.builder()
                .id(1L)
                .userId(42L)
                .token("valid-refresh-token")
                .expiresAt(LocalDateTime.now().plusDays(29))
                .revoked(false)
                .build();

        User user = createTestUser();

        when(refreshTokenRepository.findByTokenAndRevokedFalse("valid-refresh-token"))
                .thenReturn(Optional.of(storedToken));
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(user)).thenReturn("new-access");
        when(jwtService.generateRefreshToken()).thenReturn("new-refresh");
        when(jwtService.getAccessExpirationInSeconds()).thenReturn(3600L);
        when(jwtService.getRefreshExpirationMs()).thenReturn(2592000000L);
        when(refreshTokenRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        AuthResponse response = authService.refreshToken("valid-refresh-token");

        assertThat(response.getAccessToken()).isEqualTo("new-access");
        assertThat(response.getRefreshToken()).isEqualTo("new-refresh");
        // Старый токен должен быть отозван (token rotation)
        assertThat(storedToken.getRevoked()).isTrue();
    }

    @Test
    @DisplayName("refreshToken — несуществующий токен бросает InvalidTokenException")
    void refreshToken_unknownToken_throwsException() {
        when(refreshTokenRepository.findByTokenAndRevokedFalse("unknown-token"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refreshToken("unknown-token"))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    @DisplayName("refreshToken — просроченный токен бросает InvalidTokenException")
    void refreshToken_expiredToken_throwsException() {
        RefreshToken expiredToken = RefreshToken.builder()
                .id(1L)
                .userId(42L)
                .token("expired-token")
                .expiresAt(LocalDateTime.now().minusDays(1))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenAndRevokedFalse("expired-token"))
                .thenReturn(Optional.of(expiredToken));

        assertThatThrownBy(() -> authService.refreshToken("expired-token"))
                .isInstanceOf(InvalidTokenException.class);

        // Просроченный токен должен быть помечен как revoked
        verify(refreshTokenRepository).save(argThat(token -> token.getRevoked()));
    }

    // ==================== getCurrentUser ====================

    @Test
    @DisplayName("getCurrentUser — возвращает данные пользователя по id")
    void getCurrentUser_existingUser_returnsUserResponse() {
        User user = createTestUser();
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));

        UserResponse response = authService.getCurrentUser(42L);

        assertThat(response.getId()).isEqualTo(42L);
        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getFirstName()).isEqualTo("Test");
    }

    @Test
    @DisplayName("getCurrentUser — несуществующий пользователь бросает UserNotFoundException")
    void getCurrentUser_nonExistingUser_throwsException() {
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.getCurrentUser(999L))
                .isInstanceOf(UserNotFoundException.class);
    }

    // ==================== Helpers ====================

    private User createTestUser() {
        return User.builder()
                .id(42L)
                .email("user@example.com")
                .passwordHash("$2a$10$hashedpassword")
                .firstName("Test")
                .lastName("User")
                .enabled(true)
                .build();
    }
}
