package com.financeapp.portfolio.exception;

/**
 * Исключение: попытка продать больше, чем есть в портфеле.
 */
public class InsufficientQuantityException extends RuntimeException {

    public InsufficientQuantityException(String ticker, int available, int requested) {
        super("Недостаточно бумаг " + ticker + ": доступно " + available + ", запрошено " + requested);
    }
}
