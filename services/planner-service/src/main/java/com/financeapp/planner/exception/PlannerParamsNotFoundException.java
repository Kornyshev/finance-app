package com.financeapp.planner.exception;

/**
 * Исключение: параметры планировщика не найдены для пользователя.
 */
public class PlannerParamsNotFoundException extends RuntimeException {

    public PlannerParamsNotFoundException(Long userId) {
        super("Параметры планировщика не найдены для пользователя с id " + userId);
    }
}
