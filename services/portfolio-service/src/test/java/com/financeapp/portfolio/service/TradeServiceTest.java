package com.financeapp.portfolio.service;

import com.financeapp.portfolio.dto.TradeRequest;
import com.financeapp.portfolio.dto.TradeResponse;
import com.financeapp.portfolio.entity.*;
import com.financeapp.portfolio.exception.InsufficientQuantityException;
import com.financeapp.portfolio.exception.TradeNotFoundException;
import com.financeapp.portfolio.mapper.TradeMapper;
import com.financeapp.portfolio.repository.TradeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для TradeService.
 * Mockito изолирует сервис от БД и PortfolioCalculationService.
 */
@ExtendWith(MockitoExtension.class)
class TradeServiceTest {

    @Mock
    private TradeRepository tradeRepository;

    @Mock
    private TradeMapper tradeMapper;

    @Mock
    private PortfolioCalculationService calculationService;

    @InjectMocks
    private TradeService tradeService;

    // ==================== createTrade ====================

    @Test
    @DisplayName("createTrade — BUY создаёт сделку и пересчитывает позицию")
    void createTrade_buy_savesAndRecalculates() {
        Long userId = 1L;
        TradeRequest request = createBuyRequest("SBER", 10, "100.50");

        Trade trade = createTrade(1L, userId, "SBER", TradeType.BUY, 10, "100.50");
        TradeResponse expectedResponse = createTradeResponse(1L, "SBER", TradeType.BUY, 10, "100.50");

        when(tradeMapper.toEntity(request, userId)).thenReturn(trade);
        when(tradeRepository.save(trade)).thenReturn(trade);
        when(tradeMapper.toResponse(trade)).thenReturn(expectedResponse);

        TradeResponse response = tradeService.createTrade(userId, request);

        assertThat(response.getTicker()).isEqualTo("SBER");
        assertThat(response.getQuantity()).isEqualTo(10);
        verify(tradeRepository).save(trade);
        verify(calculationService).recalculatePosition(userId, "SBER");
    }

    @Test
    @DisplayName("createTrade — SELL при недостатке бумаг бросает InsufficientQuantityException")
    void createTrade_sellInsufficientQuantity_throwsException() {
        Long userId = 1L;
        TradeRequest request = createSellRequest("SBER", 50, "110.00");

        // У пользователя всего 10 бумаг
        Trade existingBuy = createTrade(1L, userId, "SBER", TradeType.BUY, 10, "100.00");
        when(tradeRepository.findByUserIdAndTicker(userId, "SBER")).thenReturn(List.of(existingBuy));

        assertThatThrownBy(() -> tradeService.createTrade(userId, request))
                .isInstanceOf(InsufficientQuantityException.class);

        verify(tradeRepository, never()).save(any());
    }

    // ==================== getTrades ====================

    @Test
    @DisplayName("getTrades — возвращает страницу сделок пользователя")
    void getTrades_returnsPagedResults() {
        Long userId = 1L;
        Pageable pageable = PageRequest.of(0, 20);
        Trade trade = createTrade(1L, userId, "SBER", TradeType.BUY, 10, "100.00");
        TradeResponse tradeResponse = createTradeResponse(1L, "SBER", TradeType.BUY, 10, "100.00");
        Page<Trade> tradePage = new PageImpl<>(List.of(trade));

        when(tradeRepository.findByUserId(userId, pageable)).thenReturn(tradePage);
        when(tradeMapper.toResponse(trade)).thenReturn(tradeResponse);

        Page<TradeResponse> result = tradeService.getTrades(userId, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).getTicker()).isEqualTo("SBER");
    }

    // ==================== getTradeById ====================

    @Test
    @DisplayName("getTradeById — несуществующая сделка бросает TradeNotFoundException")
    void getTradeById_notFound_throwsException() {
        Long userId = 1L;
        Long tradeId = 999L;

        when(tradeRepository.findByUserIdAndId(userId, tradeId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tradeService.getTradeById(userId, tradeId))
                .isInstanceOf(TradeNotFoundException.class);
    }

    // ==================== updateTrade ====================

    @Test
    @DisplayName("updateTrade — обновляет сделку и пересчитывает позицию")
    void updateTrade_success_updatesAndRecalculates() {
        Long userId = 1L;
        Long tradeId = 1L;
        TradeRequest request = createBuyRequest("SBER", 20, "105.00");

        Trade existingTrade = createTrade(tradeId, userId, "SBER", TradeType.BUY, 10, "100.00");
        TradeResponse expectedResponse = createTradeResponse(tradeId, "SBER", TradeType.BUY, 20, "105.00");

        when(tradeRepository.findByUserIdAndId(userId, tradeId)).thenReturn(Optional.of(existingTrade));
        when(tradeRepository.save(existingTrade)).thenReturn(existingTrade);
        when(tradeMapper.toResponse(existingTrade)).thenReturn(expectedResponse);

        TradeResponse response = tradeService.updateTrade(userId, tradeId, request);

        assertThat(response.getQuantity()).isEqualTo(20);
        verify(tradeMapper).updateEntity(existingTrade, request);
        verify(calculationService).recalculatePosition(userId, "SBER");
    }

    // ==================== deleteTrade ====================

    @Test
    @DisplayName("deleteTrade — удаляет сделку и пересчитывает позицию")
    void deleteTrade_success_deletesAndRecalculates() {
        Long userId = 1L;
        Long tradeId = 1L;
        Trade trade = createTrade(tradeId, userId, "SBER", TradeType.BUY, 10, "100.00");

        when(tradeRepository.findByUserIdAndId(userId, tradeId)).thenReturn(Optional.of(trade));

        tradeService.deleteTrade(userId, tradeId);

        verify(tradeRepository).delete(trade);
        verify(calculationService).recalculatePosition(userId, "SBER");
    }

    // ==================== Helpers ====================

    private TradeRequest createBuyRequest(String ticker, int quantity, String price) {
        return TradeRequest.builder()
                .ticker(ticker)
                .instrumentType(InstrumentType.STOCK)
                .tradeType(TradeType.BUY)
                .quantity(quantity)
                .price(new BigDecimal(price))
                .tradeDate(LocalDate.of(2025, 1, 15))
                .build();
    }

    private TradeRequest createSellRequest(String ticker, int quantity, String price) {
        return TradeRequest.builder()
                .ticker(ticker)
                .instrumentType(InstrumentType.STOCK)
                .tradeType(TradeType.SELL)
                .quantity(quantity)
                .price(new BigDecimal(price))
                .tradeDate(LocalDate.of(2025, 1, 20))
                .build();
    }

    private Trade createTrade(Long id, Long userId, String ticker, TradeType type, int quantity, String price) {
        return Trade.builder()
                .id(id)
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

    private TradeResponse createTradeResponse(Long id, String ticker, TradeType type, int quantity, String price) {
        return TradeResponse.builder()
                .id(id)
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
