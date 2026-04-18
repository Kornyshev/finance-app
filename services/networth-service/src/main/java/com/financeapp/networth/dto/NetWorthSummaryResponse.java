package com.financeapp.networth.dto;

import lombok.*;

import java.math.BigDecimal;

/**
 * Сводка чистой стоимости: активы, обязательства, итого.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NetWorthSummaryResponse {

    private BigDecimal totalAssets;          // Сумма ручных активов
    private BigDecimal portfolioValue;       // Стоимость портфеля (из portfolio-service)
    private BigDecimal totalAssetsWithPortfolio; // totalAssets + portfolioValue
    private BigDecimal totalLiabilities;     // Сумма обязательств
    private BigDecimal netWorth;             // totalAssetsWithPortfolio - totalLiabilities
    private Integer numberOfAssets;
    private Integer numberOfLiabilities;
}
