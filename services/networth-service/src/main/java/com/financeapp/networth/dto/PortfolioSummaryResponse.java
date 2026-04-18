package com.financeapp.networth.dto;

import lombok.*;

import java.math.BigDecimal;

/**
 * DTO для десериализации ответа от portfolio-service GET /api/v1/portfolio/summary.
 * Содержит только нужные для Net Worth расчёта поля.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioSummaryResponse {

    private BigDecimal totalValue;
    private BigDecimal totalInvested;
    private Integer numberOfPositions;
}
