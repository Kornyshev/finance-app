package com.financeapp.marketdata.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Сообщение с котировкой инструмента для Kafka-топика market-data.quotes.
 * Ключ сообщения — ticker.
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
