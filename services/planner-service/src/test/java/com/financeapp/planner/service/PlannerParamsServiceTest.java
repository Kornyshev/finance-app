package com.financeapp.planner.service;

import com.financeapp.planner.dto.PlannerParamsResponse;
import com.financeapp.planner.entity.PlannerParams;
import com.financeapp.planner.mapper.PlannerParamsMapper;
import com.financeapp.planner.repository.PlannerParamsRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit-тесты для PlannerParamsService.
 * Mockito изолирует сервис от БД и маппера.
 */
@ExtendWith(MockitoExtension.class)
class PlannerParamsServiceTest {

    @Mock
    private PlannerParamsRepository paramsRepository;

    @Mock
    private PlannerParamsMapper paramsMapper;

    @InjectMocks
    private PlannerParamsService service;

    @Test
    @DisplayName("getParams — нет сохранённых параметров → возвращает DTO с нулевыми значениями (не 404)")
    void getParams_whenNoParamsExist_returnsDefaults() {
        Long userId = 42L;
        when(paramsRepository.findByUserId(userId)).thenReturn(Optional.empty());

        PlannerParamsResponse response = service.getParams(userId);

        // Не null — сервис не бросает исключение, а возвращает дефолтный DTO,
        // что транслируется контроллером в HTTP 200 с пустым состоянием.
        assertThat(response).isNotNull();
        assertThat(response.getId()).isNull();
        assertThat(response.getInitialCapital()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.getMonthlySavings()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.getExpectedReturn()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.getHorizonYears()).isZero();
        assertThat(response.getCreatedAt()).isNull();
        assertThat(response.getUpdatedAt()).isNull();

        // Маппер не вызывается, т.к. сущности в БД нет — нечего маппить.
        verifyNoInteractions(paramsMapper);
    }

    @Test
    @DisplayName("getParams — параметры есть → маппер вызван и его результат возвращён без изменений")
    void getParams_whenParamsExist_returnsMappedResponse() {
        Long userId = 7L;
        PlannerParams entity = PlannerParams.builder()
                .id(1L)
                .userId(userId)
                .initialCapital(new BigDecimal("1000000"))
                .monthlySavings(new BigDecimal("50000"))
                .expectedReturn(new BigDecimal("10"))
                .horizonYears(10)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        PlannerParamsResponse mapped = PlannerParamsResponse.builder()
                .id(1L)
                .initialCapital(new BigDecimal("1000000"))
                .monthlySavings(new BigDecimal("50000"))
                .expectedReturn(new BigDecimal("10"))
                .horizonYears(10)
                .build();

        when(paramsRepository.findByUserId(userId)).thenReturn(Optional.of(entity));
        when(paramsMapper.toResponse(entity)).thenReturn(mapped);

        PlannerParamsResponse response = service.getParams(userId);

        assertThat(response).isSameAs(mapped);
        verify(paramsMapper).toResponse(entity);
    }
}
