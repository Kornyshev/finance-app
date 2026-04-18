package com.financeapp.portfolio.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Курс валютной пары — получается из Kafka-топика market-data.currencies.
 * Пара уникальна (например, USDRUB). Обновляется при каждом новом сообщении.
 */
@Entity
@Table(name = "currency_rates")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CurrencyRate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 10)
    private String pair;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal rate;

    @Column(name = "rate_date")
    private LocalDate rateDate;

    @Column(length = 50)
    private String source;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
