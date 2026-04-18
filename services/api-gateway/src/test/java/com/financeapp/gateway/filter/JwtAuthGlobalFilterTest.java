package com.financeapp.gateway.filter;

import com.financeapp.gateway.config.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для JwtAuthGlobalFilter.
 * Проверяют логику маршрутизации: какие запросы пропускаются, какие блокируются.
 */
@ExtendWith(MockitoExtension.class)
class JwtAuthGlobalFilterTest {

    @Mock
    private JwtUtil jwtUtil;

    @Mock
    private GatewayFilterChain chain;

    private JwtAuthGlobalFilter filter;

    @BeforeEach
    void setUp() {
        filter = new JwtAuthGlobalFilter(jwtUtil);
        // lenient — stub используется не во всех тестах (в 401-сценариях chain не вызывается)
        lenient().when(chain.filter(any())).thenReturn(Mono.empty());
    }

    @Test
    @DisplayName("Публичный путь /api/v1/auth/login — пропускает без JWT")
    void openPath_login_passesThrough() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/auth/login"));

        filter.filter(exchange, chain).block();

        verify(chain).filter(any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("Публичный путь /api/v1/auth/register — пропускает без JWT")
    void openPath_register_passesThrough() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/auth/register"));

        filter.filter(exchange, chain).block();

        verify(chain).filter(any());
    }

    @Test
    @DisplayName("Публичный путь /api/v1/auth/refresh — пропускает без JWT")
    void openPath_refresh_passesThrough() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/auth/refresh"));

        filter.filter(exchange, chain).block();

        verify(chain).filter(any());
    }

    @Test
    @DisplayName("Actuator /actuator/health — пропускает без JWT")
    void actuatorPath_passesThrough() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/actuator/health"));

        filter.filter(exchange, chain).block();

        verify(chain).filter(any());
    }

    @Test
    @DisplayName("Защищённый путь без JWT — возвращает 401")
    void protectedPath_noToken_returns401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/portfolio/positions"));

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(chain, never()).filter(any());
    }

    @Test
    @DisplayName("Защищённый путь с невалидным JWT — возвращает 401")
    void protectedPath_invalidToken_returns401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/portfolio/positions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"));

        when(jwtUtil.validateToken("invalid-token")).thenReturn(false);

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(chain, never()).filter(any());
    }

    @Test
    @DisplayName("Защищённый путь с валидным JWT — пропускает и добавляет X-User-Id")
    void protectedPath_validToken_passesWithUserId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/portfolio/positions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"));

        when(jwtUtil.validateToken("valid-token")).thenReturn(true);
        when(jwtUtil.extractUserId("valid-token")).thenReturn(42L);

        filter.filter(exchange, chain).block();

        verify(chain).filter(argThat(ex -> {
            String userIdHeader = ex.getRequest().getHeaders().getFirst("X-User-Id");
            return "42".equals(userIdHeader);
        }));
    }

    @Test
    @DisplayName("Authorization заголовок без Bearer prefix — возвращает 401")
    void protectedPath_noBearerPrefix_returns401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/planner/params")
                        .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"));

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(chain, never()).filter(any());
    }

    @Test
    @DisplayName("getOrder — возвращает отрицательное значение (выполняется рано)")
    void getOrder_returnsNegative() {
        assertThat(filter.getOrder()).isLessThan(0);
    }
}
