package com.financeapp.marketdata.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Сообщение с курсом валюты для Kafka-топика market-data.currencies.
 * Ключ сообщения — pair (например, USDRUB).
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
