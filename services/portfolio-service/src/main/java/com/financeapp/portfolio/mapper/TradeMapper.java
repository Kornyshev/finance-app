package com.financeapp.portfolio.mapper;

import com.financeapp.portfolio.dto.TradeRequest;
import com.financeapp.portfolio.dto.TradeResponse;
import com.financeapp.portfolio.entity.Trade;
import com.financeapp.portfolio.entity.TradeSource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Маппер: Trade Entity ↔ DTO.
 * Преобразует запросы в сущности и обратно,
 * чтобы не возвращать Entity напрямую из контроллера.
 */
@Component
public class TradeMapper {

    public Trade toEntity(TradeRequest request, Long userId) {
        return Trade.builder()
                .userId(userId)
                .ticker(request.getTicker().toUpperCase())
                .instrumentType(request.getInstrumentType())
                .tradeType(request.getTradeType())
                .quantity(request.getQuantity())
                .price(request.getPrice())
                .commission(request.getCommission() != null ? request.getCommission() : BigDecimal.ZERO)
                .currency(request.getCurrency() != null ? request.getCurrency() : "RUB")
                .tradeDate(request.getTradeDate())
                .source(TradeSource.MANUAL)
                .notes(request.getNotes())
                .build();
    }

    public TradeResponse toResponse(Trade trade) {
        return TradeResponse.builder()
                .id(trade.getId())
                .ticker(trade.getTicker())
                .instrumentType(trade.getInstrumentType())
                .tradeType(trade.getTradeType())
                .quantity(trade.getQuantity())
                .price(trade.getPrice())
                .commission(trade.getCommission())
                .currency(trade.getCurrency())
                .tradeDate(trade.getTradeDate())
                .source(trade.getSource())
                .notes(trade.getNotes())
                .createdAt(trade.getCreatedAt())
                .updatedAt(trade.getUpdatedAt())
                .build();
    }

    public void updateEntity(Trade trade, TradeRequest request) {
        trade.setTicker(request.getTicker().toUpperCase());
        trade.setInstrumentType(request.getInstrumentType());
        trade.setTradeType(request.getTradeType());
        trade.setQuantity(request.getQuantity());
        trade.setPrice(request.getPrice());
        trade.setCommission(request.getCommission() != null ? request.getCommission() : BigDecimal.ZERO);
        if (request.getCurrency() != null) {
            trade.setCurrency(request.getCurrency());
        }
        trade.setTradeDate(request.getTradeDate());
        trade.setNotes(request.getNotes());
    }
}
