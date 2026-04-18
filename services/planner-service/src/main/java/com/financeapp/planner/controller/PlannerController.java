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
     * Возвращает 404, если параметры не сохранены.
     */
    @GetMapping("/projection")
    public ResponseEntity<ProjectionResponse> getProjection(
            @RequestHeader("X-User-Id") Long userId) {
        PlannerParamsResponse params = paramsService.getParams(userId);
        ProjectionResponse projection = calculationService.calculate(
                params.getInitialCapital(),
                params.getMonthlySavings(),
                params.getExpectedReturn(),
                params.getHorizonYears()
        );
        return ResponseEntity.ok(projection);
    }
}
