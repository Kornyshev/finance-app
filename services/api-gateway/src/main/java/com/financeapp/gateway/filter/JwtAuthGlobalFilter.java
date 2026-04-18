package com.financeapp.gateway.filter;

import com.financeapp.gateway.config.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Глобальный фильтр JWT-аутентификации для Spring Cloud Gateway.
 *
 * Для каждого входящего запроса:
 * 1. Проверяет, является ли путь публичным (register, login, refresh, actuator)
 * 2. Если нет — извлекает JWT из заголовка Authorization: Bearer ...
 * 3. Валидирует подпись и срок действия
 * 4. Извлекает userId и добавляет заголовок X-User-Id для downstream-сервисов
 * 5. При невалидном/отсутствующем токене — возвращает 401
 *
 * Аналогия: это как JwtAuthenticationFilter в auth-service,
 * но для реактивного Gateway (WebFlux вместо Servlet).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    private final JwtUtil jwtUtil;

    /**
     * Пути, не требующие JWT-аутентификации.
     * Совпадают с permitAll() в SecurityConfig auth-service.
     */
    private static final List<String> OPEN_PATHS = List.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh"
    );

    private static final String BEARER_PREFIX = "Bearer ";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();

        // Публичные эндпоинты — пропускаем без проверки JWT
        if (isOpenPath(path)) {
            return chain.filter(exchange);
        }

        // Извлекаем токен из заголовка Authorization
        String token = extractToken(exchange.getRequest());

        if (token == null) {
            log.debug("Запрос без JWT к защищённому пути: {}", path);
            return unauthorizedResponse(exchange);
        }

        // Валидируем JWT (подпись + срок действия)
        if (!jwtUtil.validateToken(token)) {
            log.debug("Невалидный JWT для пути: {}", path);
            return unauthorizedResponse(exchange);
        }

        // Извлекаем userId и добавляем в заголовок X-User-Id
        Long userId = jwtUtil.extractUserId(token);

        // Мутируем запрос: добавляем X-User-Id для downstream-сервисов
        ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
                .header("X-User-Id", userId.toString())
                .build();

        log.debug("JWT валиден, userId={}, путь: {}", userId, path);
        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }

    /**
     * Порядок выполнения фильтра.
     * Отрицательное значение = выполняется ДО стандартных фильтров маршрутизации.
     */
    @Override
    public int getOrder() {
        return -1;
    }

    /**
     * Проверяет, является ли путь публичным (не требует JWT).
     */
    private boolean isOpenPath(String path) {
        // Actuator-эндпоинты доступны для мониторинга без JWT
        if (path.startsWith("/actuator")) {
            return true;
        }
        return OPEN_PATHS.stream().anyMatch(path::equals);
    }

    /**
     * Извлечение токена из заголовка Authorization: Bearer <token>
     */
    private String extractToken(ServerHttpRequest request) {
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            return authHeader.substring(BEARER_PREFIX.length());
        }
        return null;
    }

    /**
     * Формирование 401 Unauthorized ответа с JSON-телом.
     */
    private Mono<Void> unauthorizedResponse(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        String body = "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Требуется аутентификация\"}";
        DataBuffer buffer = response.bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));

        return response.writeWith(Mono.just(buffer));
    }
}
