package com.financeapp.planner.controller;

import com.financeapp.planner.dto.*;
import com.financeapp.planner.service.PlannerParamsService;
import com.financeapp.planner.service.ProjectionCalculationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Контроллер планировщика капитала.
 * Предоставляет CRUD для параметров и расчёт прогнозов.
 */
@RestController
@RequestMapping("/api/v1/planner")
@RequiredArgsConstructor
public class PlannerController {

    private final PlannerParamsService paramsService;
    private final ProjectionCalculationService calculationService;

    /**
     * Получить сохранённые параметры планировщика.
     */
    @GetMapping("/params")
    public ResponseEntity<PlannerParamsResponse> getParams(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(paramsService.getParams(userId));
    }

    /**
     * Создать или обновить параметры планировщика (upsert).
     */
    @PutMapping("/params")
    public ResponseEntity<PlannerParamsResponse> saveOrUpdateParams(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody PlannerParamsRequest request) {
        return ResponseEntity.ok(paramsService.saveOrUpdateParams(userId, request));
    }

    /**
     * Stateless расчёт прогноза (для фронтенд-ползунков).
     * Принимает параметры в теле запроса, не сохраняет в БД.
     */
    @PostMapping("/calculate")
    public ResponseEntity<ProjectionResponse> calculate(
            @Valid @RequestBody ProjectionRequest request) {
        ProjectionResponse projection = calculationService.calculate(
                request.getInitialCapital(),
                request.getMonthlySavings(),
                request.getExpectedReturn(),
                request.getHorizonYears()
        );
        return ResponseEntity.ok(projection);
    }

    /**
     * Расчёт прогноза по сохранённым параметрам.
     * Возвращает 200 с прогнозом, если у пользователя есть сохранённые параметры.
     * Возвращает 204 No Content, если параметры ещё не настроены.
     */
    @GetMapping("/projection")
    public ResponseEntity<ProjectionResponse> getProjection(
            @RequestHeader("X-User-Id") Long userId) {
        PlannerParamsResponse params = paramsService.getParams(userId);

        // Если у пользователя нет сохранённых параметров (params.id == null),
        // прогноз не имеет смысла: математически он будет пустым (нули). В этом
        // случае возвращаем 204 No Content, чтобы фронтенд мог показать
        // подсказку «Настройте параметры в Планировщике» вместо нулевого
        // прогноза. Эндпоинт GET /params при этом продолжает возвращать 200
        // с дефолтами — там это семантически уместно.
        if (params.getId() == null) {
            return ResponseEntity.noContent().build();
        }

        ProjectionResponse projection = calculationService.calculate(
                params.getInitialCapital(),
                params.getMonthlySavings(),
                params.getExpectedReturn(),
                params.getHorizonYears()
        );
        return ResponseEntity.ok(projection);
    }
}
