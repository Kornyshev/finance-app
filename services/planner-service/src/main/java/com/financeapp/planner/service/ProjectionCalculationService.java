package com.financeapp.planner.service;

import com.financeapp.planner.dto.ProjectionResponse;
import com.financeapp.planner.dto.YearlyDataPoint;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Сервис расчёта прогноза роста капитала.
 * Формула: помесячное начисление доходности.
 * Каждый месяц: capital += capital * monthlyRate + monthlySavings
 */
@Service
public class ProjectionCalculationService {

    // Масштаб для промежуточных вычислений (высокая точность)
    private static final int CALC_SCALE = 10;
    // Масштаб для отображения денежных сумм
    private static final int MONEY_SCALE = 2;

    /**
     * Рассчитать прогноз роста капитала.
     *
     * @param initialCapital начальный капитал
     * @param monthlySavings ежемесячные пополнения
     * @param annualReturn   ожидаемая годовая доходность (в процентах, например 10.0 = 10%)
     * @param horizonYears   горизонт в годах
     * @return прогноз с годовой детализацией
     */
    public ProjectionResponse calculate(BigDecimal initialCapital,
                                        BigDecimal monthlySavings,
                                        BigDecimal annualReturn,
                                        int horizonYears) {
        // Горизонт 0 — пустой прогноз, капитал не меняется
        if (horizonYears == 0) {
            return ProjectionResponse.builder()
                    .totalContributions(BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .totalReturn(BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .finalCapital(initialCapital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .yearlyData(List.of())
                    .build();
        }

        // monthlyRate = annualReturn / 100 / 12
        BigDecimal monthlyRate = annualReturn
                .divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP)
                .divide(BigDecimal.valueOf(12), CALC_SCALE, RoundingMode.HALF_UP);

        BigDecimal capital = initialCapital;
        List<YearlyDataPoint> yearlyData = new ArrayList<>();

        for (int year = 1; year <= horizonYears; year++) {
            BigDecimal capitalStart = capital;
            BigDecimal yearContributions = BigDecimal.ZERO;

            for (int month = 1; month <= 12; month++) {
                // Начисление доходности на текущий капитал
                BigDecimal investmentReturn = capital.multiply(monthlyRate);
                // Капитал растёт на доходность + пополнение
                capital = capital.add(investmentReturn).add(monthlySavings);
                yearContributions = yearContributions.add(monthlySavings);
            }

            // Доход за год = капитал в конце - капитал в начале - пополнения за год
            BigDecimal yearReturn = capital.subtract(capitalStart).subtract(yearContributions);

            yearlyData.add(YearlyDataPoint.builder()
                    .year(year)
                    .capitalStart(capitalStart.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .contributions(yearContributions.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .investmentReturn(yearReturn.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .capitalEnd(capital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .build());
        }

        // Итого пополнений = monthlySavings * 12 * horizonYears
        BigDecimal totalContributions = monthlySavings
                .multiply(BigDecimal.valueOf(12L * horizonYears));

        // Итого доход = финальный капитал - начальный капитал - все пополнения
        BigDecimal totalReturn = capital.subtract(initialCapital).subtract(totalContributions);

        return ProjectionResponse.builder()
                .totalContributions(totalContributions.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .totalReturn(totalReturn.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .finalCapital(capital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .yearlyData(yearlyData)
                .build();
    }
}
