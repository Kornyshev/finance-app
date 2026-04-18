package com.financeapp.portfolio.dto;

import com.financeapp.portfolio.entity.InstrumentType;
import com.financeapp.portfolio.entity.TradeSource;
import com.financeapp.portfolio.entity.TradeType;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * DTO ответа для сделки.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TradeResponse {

    private Long id;
    private String ticker;
    private InstrumentType instrumentType;
    private TradeType tradeType;
    private Integer quantity;
    private BigDecimal price;
    private BigDecimal commission;
    private String currency;
    private LocalDate tradeDate;
    private TradeSource source;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
