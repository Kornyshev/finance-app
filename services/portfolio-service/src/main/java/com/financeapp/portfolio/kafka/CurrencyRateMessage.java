package com.financeapp.portfolio.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DTO сообщения с курсом валюты из топика market-data.currencies.
 * Формат идентичен CurrencyRateMessage в market-data-service.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CurrencyRateMessage {

    private String pair;
    private BigDecimal rate;
    private LocalDate date;
    private String source;
}
