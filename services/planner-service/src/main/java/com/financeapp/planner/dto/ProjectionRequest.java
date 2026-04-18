package com.financeapp.planner.dto;

import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * DTO для stateless расчёта прогноза (POST /calculate).
 * Те же поля, что PlannerParamsRequest, но без сохранения в БД.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProjectionRequest {

    @NotNull(message = "Начальный капитал обязателен")
    @DecimalMin(value = "0", message = "Начальный капитал не может быть отрицательным")
    private BigDecimal initialCapital;

    @NotNull(message = "Ежемесячные пополнения обязательны")
    @DecimalMin(value = "0", message = "Ежемесячные пополнения не могут быть отрицательными")
    private BigDecimal monthlySavings;

    @NotNull(message = "Ожидаемая доходность обязательна")
    @DecimalMin(value = "-100", message = "Доходность не может быть меньше -100%")
    @DecimalMax(value = "1000", message = "Доходность не может превышать 1000%")
    private BigDecimal expectedReturn;

    @NotNull(message = "Горизонт инвестирования обязателен")
    @Min(value = 0, message = "Горизонт не может быть отрицательным")
    @Max(value = 100, message = "Горизонт не может превышать 100 лет")
    private Integer horizonYears;
}
