package com.financeapp.portfolio.dto;

import lombok.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * DTO для P&L по позициям (для столбчатой диаграммы).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PnlResponse {

    private List<PnlItem> items;
    private BigDecimal totalPnl;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PnlItem {
        private String ticker;
        private String instrumentName;
        private BigDecimal unrealizedPnl;
        private BigDecimal unrealizedPnlPercent;
        private BigDecimal currentValue;
        private BigDecimal totalInvested;
    }
}
