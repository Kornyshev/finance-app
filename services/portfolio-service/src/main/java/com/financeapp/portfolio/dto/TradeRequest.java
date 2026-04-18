package com.financeapp.portfolio.dto;

import com.financeapp.portfolio.entity.InstrumentType;
import com.financeapp.portfolio.entity.TradeType;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DTO для создания/обновления сделки.
 * Валидация с русскоязычными сообщениями (учебный проект).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TradeRequest {

    @NotBlank(message = "Тикер обязателен")
    @Size(max = 20, message = "Тикер не должен превышать 20 символов")
    private String ticker;

    @NotNull(message = "Тип инструмента обязателен")
    private InstrumentType instrumentType;

    @NotNull(message = "Тип сделки обязателен")
    private TradeType tradeType;

    @NotNull(message = "Количество обязательно")
    @Positive(message = "Количество должно быть положительным")
    private Integer quantity;

    @NotNull(message = "Цена обязательна")
    @Positive(message = "Цена должна быть положительной")
    private BigDecimal price;

    @PositiveOrZero(message = "Комиссия не может быть отрицательной")
    private BigDecimal commission;

    @Size(max = 3, message = "Валюта — код из 3 символов")
    private String currency;

    @NotNull(message = "Дата сделки обязательна")
    private LocalDate tradeDate;

    @Size(max = 500, message = "Заметка не должна превышать 500 символов")
    private String notes;
}
