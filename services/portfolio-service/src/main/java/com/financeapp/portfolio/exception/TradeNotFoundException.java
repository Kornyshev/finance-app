package com.financeapp.portfolio.exception;

/**
 * Исключение: сделка не найдена.
 */
public class TradeNotFoundException extends RuntimeException {

    public TradeNotFoundException(Long tradeId) {
        super("Сделка с id " + tradeId + " не найдена");
    }
}
