package com.financeapp.planner.dto;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DTO ответа для параметров планировщика.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlannerParamsResponse {

    private Long id;
    private BigDecimal initialCapital;
    private BigDecimal monthlySavings;
    private BigDecimal expectedReturn;
    private Integer horizonYears;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
