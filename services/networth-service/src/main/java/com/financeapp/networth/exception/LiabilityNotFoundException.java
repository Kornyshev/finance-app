package com.financeapp.networth.exception;

/**
 * Исключение: обязательство не найдено.
 */
public class LiabilityNotFoundException extends RuntimeException {

    public LiabilityNotFoundException(Long liabilityId) {
        super("Обязательство с id " + liabilityId + " не найдено");
    }
}
