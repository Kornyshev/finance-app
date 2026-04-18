package com.financeapp.portfolio.dto;

import lombok.*;

import java.math.BigDecimal;

/**
 * Сводка по портфелю: общая стоимость, вложения, PnL.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioSummaryResponse {

    private BigDecimal totalValue;
    private BigDecimal totalInvested;
    private BigDecimal unrealizedPnl;
    private BigDecimal unrealizedPnlPercent;
    private Integer numberOfPositions;
}
