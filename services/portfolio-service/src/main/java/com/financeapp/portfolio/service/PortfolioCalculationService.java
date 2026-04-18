package com.financeapp.portfolio.service;

import com.financeapp.portfolio.entity.PortfolioPosition;
import com.financeapp.portfolio.entity.Trade;
import com.financeapp.portfolio.entity.TradeType;
import com.financeapp.portfolio.repository.PortfolioPositionRepository;
import com.financeapp.portfolio.repository.TradeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Сервис пересчёта позиций портфеля.
 * Позиция — кэш, всегда пересчитывается заново из всех сделок.
 * VWAP = сумма(buy.quantity × buy.price) / сумма(buy.quantity).
 */
@Service
@RequiredArgsConstructor
public class PortfolioCalculationService {

    private final TradeRepository tradeRepository;
    private final PortfolioPositionRepository positionRepository;

    /**
     * Пересчитать позицию по конкретному тикеру для пользователя.
     * Если totalQuantity ≤ 0 — удаляем позицию (все бумаги проданы).
     */
    @Transactional
    public void recalculatePosition(Long userId, String ticker) {
        List<Trade> trades = tradeRepository.findByUserIdAndTicker(userId, ticker);

        // Суммируем покупки и продажи
        int buyQuantity = 0;
        BigDecimal buyTotal = BigDecimal.ZERO;
        int sellQuantity = 0;

        for (Trade trade : trades) {
            if (trade.getTradeType() == TradeType.BUY) {
                buyQuantity += trade.getQuantity();
                buyTotal = buyTotal.add(trade.getPrice().multiply(BigDecimal.valueOf(trade.getQuantity())));
            } else {
                sellQuantity += trade.getQuantity();
            }
        }

        int totalQuantity = buyQuantity - sellQuantity;

        // Если все бумаги проданы — удаляем позицию
        if (totalQuantity <= 0) {
            positionRepository.deleteByUserIdAndTicker(userId, ticker);
            return;
        }

        // VWAP — средневзвешенная цена покупки
        BigDecimal averagePrice = buyTotal.divide(BigDecimal.valueOf(buyQuantity), 6, RoundingMode.HALF_UP);
        BigDecimal totalInvested = averagePrice.multiply(BigDecimal.valueOf(totalQuantity))
                .setScale(2, RoundingMode.HALF_UP);

        // Тип инструмента берём из первой сделки
        var instrumentType = trades.get(0).getInstrumentType();

        // Обновляем или создаём позицию
        PortfolioPosition position = positionRepository.findByUserIdAndTicker(userId, ticker)
                .orElse(PortfolioPosition.builder()
                        .userId(userId)
                        .ticker(ticker)
                        .build());

        position.setInstrumentType(instrumentType);
        position.setTotalQuantity(totalQuantity);
        position.setAveragePrice(averagePrice);
        position.setTotalInvested(totalInvested);
        position.setRecalculatedAt(LocalDateTime.now());

        // currentPrice пока null (будет приходить из Kafka)
        // Пересчитываем currentValue и PnL только если есть текущая цена
        if (position.getCurrentPrice() != null) {
            BigDecimal currentValue = position.getCurrentPrice()
                    .multiply(BigDecimal.valueOf(totalQuantity))
                    .setScale(2, RoundingMode.HALF_UP);
            position.setCurrentValue(currentValue);

            BigDecimal pnl = currentValue.subtract(totalInvested);
            position.setUnrealizedPnl(pnl);

            if (totalInvested.compareTo(BigDecimal.ZERO) != 0) {
                BigDecimal pnlPercent = pnl.divide(totalInvested, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100));
                position.setUnrealizedPnlPercent(pnlPercent);
            }
        } else {
            position.setCurrentValue(null);
            position.setUnrealizedPnl(null);
            position.setUnrealizedPnlPercent(null);
        }

        positionRepository.save(position);
    }

    /**
     * Пересчитать все позиции пользователя.
     */
    @Transactional
    public void recalculateAll(Long userId) {
        List<PortfolioPosition> positions = positionRepository.findByUserId(userId);
        for (PortfolioPosition position : positions) {
            recalculatePosition(userId, position.getTicker());
        }
    }
}
