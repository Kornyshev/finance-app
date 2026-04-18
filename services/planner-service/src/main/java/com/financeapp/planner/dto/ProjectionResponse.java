package com.financeapp.planner.dto;

import lombok.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * DTO ответа с прогнозом роста капитала.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProjectionResponse {

    private BigDecimal totalContributions;
    private BigDecimal totalReturn;
    private BigDecimal finalCapital;
    private List<YearlyDataPoint> yearlyData;
}
