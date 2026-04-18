package com.financeapp.portfolio.dto;

import com.financeapp.portfolio.entity.InstrumentType;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DTO ответа для позиции портфеля.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioPositionResponse {

    private String ticker;
    private String instrumentName;
    private InstrumentType instrumentType;
    private Integer totalQuantity;
    private BigDecimal averagePrice;
    private BigDecimal totalInvested;
    private BigDecimal currentPrice;
    private BigDecimal currentValue;
    private BigDecimal unrealizedPnl;
    private BigDecimal unrealizedPnlPercent;
    private LocalDateTime priceUpdatedAt;
    private LocalDateTime recalculatedAt;
}
