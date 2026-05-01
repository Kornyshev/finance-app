package com.financeapp.planner.controller;

import com.financeapp.planner.dto.PlannerParamsResponse;
import com.financeapp.planner.dto.ProjectionResponse;
import com.financeapp.planner.service.PlannerParamsService;
import com.financeapp.planner.service.ProjectionCalculationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit-тесты для PlannerController.
 * Mockito изолирует контроллер от сервисов и БД.
 */
@ExtendWith(MockitoExtension.class)
class PlannerControllerTest {

    @Mock
    private PlannerParamsService paramsService;

    @Mock
    private ProjectionCalculationService calculationService;

    @InjectMocks
    private PlannerController controller;

    @Test
    @DisplayName("getProjection — нет сохранённых параметров → 204 No Content, калькулятор не вызывается")
    void getProjection_whenNoParamsExist_returns204() {
        Long userId = 42L;
        // Сервис возвращает дефолтный DTO с id == null — это маркер
        // «параметры не сохранены» (поведение из задачи 015).
        PlannerParamsResponse defaults = PlannerParamsResponse.builder()
                .id(null)
                .initialCapital(BigDecimal.ZERO)
                .monthlySavings(BigDecimal.ZERO)
                .expectedReturn(BigDecimal.ZERO)
                .horizonYears(0)
                .build();
        when(paramsService.getParams(userId)).thenReturn(defaults);

        ResponseEntity<ProjectionResponse> response = controller.getProjection(userId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();

        // Расчёт прогноза не запускался — нет смысла считать «нулевой» прогноз.
        verifyNoInteractions(calculationService);
    }

    @Test
    @DisplayName("getProjection — параметры сохранены → 200 с реальным прогнозом")
    void getProjection_whenParamsExist_returns200WithProjection() {
        Long userId = 7L;
        PlannerParamsResponse saved = PlannerParamsResponse.builder()
                .id(1L)
                .initialCapital(new BigDecimal("1000000"))
                .monthlySavings(new BigDecimal("50000"))
                .expectedReturn(new BigDecimal("10"))
                .horizonYears(10)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        ProjectionResponse projection = ProjectionResponse.builder()
                .totalContributions(new BigDecimal("6000000.00"))
                .totalReturn(new BigDecimal("4000000.00"))
                .finalCapital(new BigDecimal("11000000.00"))
                .yearlyData(List.of())
                .build();

        when(paramsService.getParams(userId)).thenReturn(saved);
        when(calculationService.calculate(
                saved.getInitialCapital(),
                saved.getMonthlySavings(),
                saved.getExpectedReturn(),
                saved.getHorizonYears())).thenReturn(projection);

        ResponseEntity<ProjectionResponse> response = controller.getProjection(userId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(projection);
        verify(calculationService).calculate(
                saved.getInitialCapital(),
                saved.getMonthlySavings(),
                saved.getExpectedReturn(),
                saved.getHorizonYears());
    }
}
