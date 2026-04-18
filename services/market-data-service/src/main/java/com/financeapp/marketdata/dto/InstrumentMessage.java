package com.financeapp.marketdata.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Сообщение с метаданными инструмента для Kafka-топика market-data.instruments.
 * Ключ сообщения — ticker.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstrumentMessage {

    private String ticker;
    private String shortName;
    private String fullName;
    private String type;
    private String board;
    private String currency;
    private Integer lotSize;
    private BigDecimal faceValue;
}
