package com.financeapp.portfolio.service;

import com.financeapp.portfolio.entity.*;
import com.financeapp.portfolio.repository.PortfolioPositionRepository;
import com.financeapp.portfolio.repository.TradeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для PortfolioCalculationService.
 * Проверяем расчёт VWAP, обработку покупок/продаж, удаление нулевых позиций.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioCalculationServiceTest {

    @Mock
    private TradeRepository tradeRepository;

    @Mock
    private PortfolioPositionRepository positionRepository;

    @InjectMocks
    private PortfolioCalculationService calculationService;

    // ==================== recalculatePosition ====================

    @Test
    @DisplayName("recalculatePosition — одна покупка создаёт позицию с правильной ценой")
    void recalculatePosition_singleBuy_createsPosition() {
        Long userId = 1L;
        String ticker = "SBER";

        // Одна покупка: 10 акций по 100
        Trade buy = createTrade(userId, ticker, TradeType.BUY, 10, "100.000000");
        when(tradeRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(List.of(buy));
        when(positionRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(Optional.empty());

        calculationService.recalculatePosition(userId, ticker);

        ArgumentCaptor<PortfolioPosition> captor = ArgumentCaptor.forClass(PortfolioPosition.class);
        verify(positionRepository).save(captor.capture());

        PortfolioPosition saved = captor.getValue();
        assertThat(saved.getTotalQuantity()).isEqualTo(10);
        assertThat(saved.getAveragePrice()).isEqualByComparingTo("100.000000");
        assertThat(saved.getTotalInvested()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("recalculatePosition — VWAP корректно рассчитывается для нескольких покупок")
    void recalculatePosition_multipleBuys_calculatesVWAP() {
        Long userId = 1L;
        String ticker = "GAZP";

        // Покупка 1: 10 по 150, покупка 2: 20 по 180
        // VWAP = (10*150 + 20*180) / (10+20) = (1500 + 3600) / 30 = 170
        Trade buy1 = createTrade(userId, ticker, TradeType.BUY, 10, "150.000000");
        Trade buy2 = createTrade(userId, ticker, TradeType.BUY, 20, "180.000000");
        when(tradeRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(List.of(buy1, buy2));
        when(positionRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(Optional.empty());

        calculationService.recalculatePosition(userId, ticker);

        ArgumentCaptor<PortfolioPosition> captor = ArgumentCaptor.forClass(PortfolioPosition.class);
        verify(positionRepository).save(captor.capture());

        PortfolioPosition saved = captor.getValue();
        assertThat(saved.getTotalQuantity()).isEqualTo(30);
        assertThat(saved.getAveragePrice()).isEqualByComparingTo("170.000000");
        // totalInvested = 170 * 30 = 5100
        assertThat(saved.getTotalInvested()).isEqualByComparingTo("5100.00");
    }

    @Test
    @DisplayName("recalculatePosition — покупка + продажа уменьшает количество, VWAP не меняется")
    void recalculatePosition_buyAndSell_reducesQuantity() {
        Long userId = 1L;
        String ticker = "LKOH";

        // Купили 20 по 200, продали 5
        Trade buy = createTrade(userId, ticker, TradeType.BUY, 20, "200.000000");
        Trade sell = createTrade(userId, ticker, TradeType.SELL, 5, "220.000000");
        when(tradeRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(List.of(buy, sell));
        when(positionRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(Optional.empty());

        calculationService.recalculatePosition(userId, ticker);

        ArgumentCaptor<PortfolioPosition> captor = ArgumentCaptor.forClass(PortfolioPosition.class);
        verify(positionRepository).save(captor.capture());

        PortfolioPosition saved = captor.getValue();
        assertThat(saved.getTotalQuantity()).isEqualTo(15);
        // VWAP всё ещё 200 (средняя цена покупки не зависит от продаж)
        assertThat(saved.getAveragePrice()).isEqualByComparingTo("200.000000");
        // totalInvested = 200 * 15 = 3000
        assertThat(saved.getTotalInvested()).isEqualByComparingTo("3000.00");
    }

    @Test
    @DisplayName("recalculatePosition — все бумаги проданы → позиция удаляется")
    void recalculatePosition_allSold_deletesPosition() {
        Long userId = 1L;
        String ticker = "YNDX";

        // Купили 10, продали 10
        Trade buy = createTrade(userId, ticker, TradeType.BUY, 10, "300.000000");
        Trade sell = createTrade(userId, ticker, TradeType.SELL, 10, "350.000000");
        when(tradeRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(List.of(buy, sell));

        calculationService.recalculatePosition(userId, ticker);

        verify(positionRepository).deleteByUserIdAndTicker(userId, ticker);
        verify(positionRepository, never()).save(any());
    }

    @Test
    @DisplayName("recalculatePosition — нет сделок → позиция удаляется")
    void recalculatePosition_noTrades_deletesPosition() {
        Long userId = 1L;
        String ticker = "VTBR";

        when(tradeRepository.findByUserIdAndTicker(userId, ticker)).thenReturn(Collections.emptyList());

        calculationService.recalculatePosition(userId, ticker);

        verify(positionRepository).deleteByUserIdAndTicker(userId, ticker);
        verify(positionRepository, never()).save(any());
    }

    // ==================== Helpers ====================

    private Trade createTrade(Long userId, String ticker, TradeType type, int quantity, String price) {
        return Trade.builder()
                .userId(userId)
                .ticker(ticker)
                .instrumentType(InstrumentType.STOCK)
                .tradeType(type)
                .quantity(quantity)
                .price(new BigDecimal(price))
                .commission(BigDecimal.ZERO)
                .currency("RUB")
                .tradeDate(LocalDate.of(2025, 1, 15))
                .source(TradeSource.MANUAL)
                .build();
    }
}
