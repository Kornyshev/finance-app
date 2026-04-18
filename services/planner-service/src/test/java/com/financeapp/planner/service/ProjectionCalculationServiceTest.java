package com.financeapp.planner.service;

import com.financeapp.planner.dto.ProjectionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты для ProjectionCalculationService.
 * Проверяем формулу помесячного начисления доходности.
 * Допуск ±100₽ для компенсации погрешности округлений.
 */
class ProjectionCalculationServiceTest {

    private final ProjectionCalculationService service = new ProjectionCalculationService();

    @Test
    @DisplayName("1M₽ initial, 0 monthly, 10% annual, 10 years → ~2,707,041₽")
    void calculate_initialCapitalOnly_compoundMonthly() {
        // 1,000,000₽ при 10% годовых, помесячное начисление, 10 лет
        // Ожидаемый результат: ≈ 2,707,041₽
        ProjectionResponse result = service.calculate(
                new BigDecimal("1000000"),
                BigDecimal.ZERO,
                new BigDecimal("10"),
                10
        );

        assertThat(result.getFinalCapital().doubleValue())
                .isCloseTo(2707041.0, org.assertj.core.data.Offset.offset(100.0));
        assertThat(result.getTotalContributions()).isEqualByComparingTo("0.00");
        assertThat(result.getTotalReturn().doubleValue())
                .isCloseTo(1707041.0, org.assertj.core.data.Offset.offset(100.0));
        assertThat(result.getYearlyData()).hasSize(10);

        // Проверяем первый год
        assertThat(result.getYearlyData().get(0).getYear()).isEqualTo(1);
        assertThat(result.getYearlyData().get(0).getCapitalStart())
                .isEqualByComparingTo("1000000.00");
        assertThat(result.getYearlyData().get(0).getContributions())
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("0₽ initial, 100K₽/month, 10% annual, 10 years → ~20,484,504₽")
    void calculate_monthlySavingsOnly_compoundMonthly() {
        // 0₽ начальный, 100,000₽/мес при 10% годовых, 10 лет
        // FV annuity = PMT * [((1+r)^n - 1) / r], r=0.1/12, n=120 → ≈ 20,484,504₽
        ProjectionResponse result = service.calculate(
                BigDecimal.ZERO,
                new BigDecimal("100000"),
                new BigDecimal("10"),
                10
        );

        assertThat(result.getFinalCapital().doubleValue())
                .isCloseTo(20484504.0, org.assertj.core.data.Offset.offset(100.0));
        assertThat(result.getTotalContributions()).isEqualByComparingTo("12000000.00");
        assertThat(result.getYearlyData()).hasSize(10);
    }

    @Test
    @DisplayName("Horizon 0 → empty list, finalCapital = initialCapital")
    void calculate_zeroHorizon_returnsInitialCapital() {
        ProjectionResponse result = service.calculate(
                new BigDecimal("500000"),
                new BigDecimal("50000"),
                new BigDecimal("12"),
                0
        );

        assertThat(result.getFinalCapital()).isEqualByComparingTo("500000.00");
        assertThat(result.getTotalContributions()).isEqualByComparingTo("0.00");
        assertThat(result.getTotalReturn()).isEqualByComparingTo("0.00");
        assertThat(result.getYearlyData()).isEmpty();
    }

    @Test
    @DisplayName("Combined: 500K initial + 50K/month, 8% annual, 5 years")
    void calculate_combinedCapitalAndSavings() {
        // Комбинированный тест: начальный капитал + ежемесячные пополнения
        ProjectionResponse result = service.calculate(
                new BigDecimal("500000"),
                new BigDecimal("50000"),
                new BigDecimal("8"),
                5
        );

        // Финальный капитал должен быть больше суммы пополнений + начального капитала
        BigDecimal totalInvested = new BigDecimal("500000")
                .add(new BigDecimal("50000").multiply(new BigDecimal("60")));
        assertThat(result.getFinalCapital()).isGreaterThan(totalInvested.setScale(2));

        assertThat(result.getTotalContributions()).isEqualByComparingTo("3000000.00");
        assertThat(result.getTotalReturn()).isPositive();
        assertThat(result.getYearlyData()).hasSize(5);

        // Каждый год капитал в конце должен расти
        for (int i = 1; i < result.getYearlyData().size(); i++) {
            assertThat(result.getYearlyData().get(i).getCapitalEnd())
                    .isGreaterThan(result.getYearlyData().get(i - 1).getCapitalEnd());
        }
    }

    @Test
    @DisplayName("Zero return → capital grows only by contributions")
    void calculate_zeroReturn_onlyContributions() {
        // 0% доходность — капитал растёт только за счёт пополнений
        ProjectionResponse result = service.calculate(
                new BigDecimal("100000"),
                new BigDecimal("10000"),
                BigDecimal.ZERO,
                3
        );

        // Финальный капитал = начальный + пополнения (без доходности)
        BigDecimal expected = new BigDecimal("100000")
                .add(new BigDecimal("10000").multiply(new BigDecimal("36")));
        assertThat(result.getFinalCapital()).isEqualByComparingTo(expected.setScale(2));
        assertThat(result.getTotalReturn()).isEqualByComparingTo("0.00");
    }
}
