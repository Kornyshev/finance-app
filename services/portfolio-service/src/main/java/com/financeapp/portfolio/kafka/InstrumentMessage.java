package com.financeapp.portfolio.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * DTO сообщения с метаданными инструмента из топика market-data.instruments.
 * Формат идентичен InstrumentMessage в market-data-service.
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
