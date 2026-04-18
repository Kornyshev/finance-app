package com.financeapp.portfolio.service;

import com.financeapp.portfolio.dto.TradeRequest;
import com.financeapp.portfolio.dto.TradeResponse;
import com.financeapp.portfolio.entity.Trade;
import com.financeapp.portfolio.entity.TradeType;
import com.financeapp.portfolio.exception.InsufficientQuantityException;
import com.financeapp.portfolio.exception.TradeNotFoundException;
import com.financeapp.portfolio.mapper.TradeMapper;
import com.financeapp.portfolio.repository.TradeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Сервис управления сделками.
 * Каждая мутация (create/update/delete) пересчитывает позицию портфеля.
 */
@Service
@RequiredArgsConstructor
public class TradeService {

    private final TradeRepository tradeRepository;
    private final TradeMapper tradeMapper;
    private final PortfolioCalculationService calculationService;

    /**
     * Создать сделку. При SELL проверяем, что хватает бумаг в портфеле.
     */
    @Transactional
    public TradeResponse createTrade(Long userId, TradeRequest request) {
        // Проверяем наличие бумаг при продаже
        if (request.getTradeType() == TradeType.SELL) {
            validateSellQuantity(userId, request.getTicker().toUpperCase(), request.getQuantity());
        }

        Trade trade = tradeMapper.toEntity(request, userId);
        trade = tradeRepository.save(trade);

        // Пересчитываем позицию после сохранения сделки
        calculationService.recalculatePosition(userId, trade.getTicker());

        return tradeMapper.toResponse(trade);
    }

    /**
     * Получить сделки пользователя с пагинацией.
     */
    public Page<TradeResponse> getTrades(Long userId, Pageable pageable) {
        return tradeRepository.findByUserId(userId, pageable)
                .map(tradeMapper::toResponse);
    }

    /**
     * Получить конкретную сделку по id.
     */
    public TradeResponse getTradeById(Long userId, Long tradeId) {
        Trade trade = tradeRepository.findByUserIdAndId(userId, tradeId)
                .orElseThrow(() -> new TradeNotFoundException(tradeId));
        return tradeMapper.toResponse(trade);
    }

    /**
     * Обновить сделку. При смене тикера — пересчитать позиции обоих тикеров.
     */
    @Transactional
    public TradeResponse updateTrade(Long userId, Long tradeId, TradeRequest request) {
        Trade trade = tradeRepository.findByUserIdAndId(userId, tradeId)
                .orElseThrow(() -> new TradeNotFoundException(tradeId));

        String oldTicker = trade.getTicker();
        String newTicker = request.getTicker().toUpperCase();

        tradeMapper.updateEntity(trade, request);
        trade = tradeRepository.save(trade);

        // Пересчитываем позицию нового тикера
        calculationService.recalculatePosition(userId, newTicker);

        // Если тикер изменился — пересчитываем и старый
        if (!oldTicker.equals(newTicker)) {
            calculationService.recalculatePosition(userId, oldTicker);
        }

        return tradeMapper.toResponse(trade);
    }

    /**
     * Удалить сделку и пересчитать позицию.
     */
    @Transactional
    public void deleteTrade(Long userId, Long tradeId) {
        Trade trade = tradeRepository.findByUserIdAndId(userId, tradeId)
                .orElseThrow(() -> new TradeNotFoundException(tradeId));

        String ticker = trade.getTicker();
        tradeRepository.delete(trade);

        // Пересчитываем позицию после удаления
        calculationService.recalculatePosition(userId, ticker);
    }

    /**
     * Проверить, что у пользователя достаточно бумаг для продажи.
     * Подсчитываем текущее количество из всех сделок по тикеру.
     */
    private void validateSellQuantity(Long userId, String ticker, int sellQuantity) {
        var trades = tradeRepository.findByUserIdAndTicker(userId, ticker);
        int currentQuantity = trades.stream()
                .mapToInt(t -> t.getTradeType() == TradeType.BUY ? t.getQuantity() : -t.getQuantity())
                .sum();

        if (currentQuantity < sellQuantity) {
            throw new InsufficientQuantityException(ticker, currentQuantity, sellQuantity);
        }
    }
}
