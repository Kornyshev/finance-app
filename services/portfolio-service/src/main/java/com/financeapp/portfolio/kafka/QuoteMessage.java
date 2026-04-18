package com.financeapp.portfolio.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DTO сообщения с котировкой из топика market-data.quotes.
 * Формат идентичен QuoteMessage в market-data-service.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuoteMessage {

    private String ticker;
    private String board;
    private BigDecimal price;
    private BigDecimal previousClose;
    private BigDecimal change;
    private BigDecimal changePercent;
    private Long volume;
    private LocalDateTime timestamp;
}
