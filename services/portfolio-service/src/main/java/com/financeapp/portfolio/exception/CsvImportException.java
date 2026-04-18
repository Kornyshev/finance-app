package com.financeapp.portfolio.exception;

/**
 * Исключение при импорте CSV: пустой файл, неверный формат, отсутствие заголовка и т.д.
 */
public class CsvImportException extends RuntimeException {

    public CsvImportException(String message) {
        super(message);
    }
}
