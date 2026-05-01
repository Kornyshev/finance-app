package com.financeapp.planner.service;

import com.financeapp.planner.dto.PlannerParamsRequest;
import com.financeapp.planner.dto.PlannerParamsResponse;
import com.financeapp.planner.entity.PlannerParams;
import com.financeapp.planner.mapper.PlannerParamsMapper;
import com.financeapp.planner.repository.PlannerParamsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Сервис управления параметрами планировщика.
 * Один набор параметров на пользователя — PUT делает upsert.
 */
@Service
@RequiredArgsConstructor
public class PlannerParamsService {

    private final PlannerParamsRepository paramsRepository;
    private final PlannerParamsMapper paramsMapper;

    /**
     * Получить сохранённые параметры пользователя.
     * Если пользователь ещё не настраивал планировщик — возвращаем DTO
     * с нулевыми значениями вместо 404. «Пустое состояние» для нового
     * пользователя — нормальная ситуация, а не «ресурс не найден»:
     * фронтенд по этим нулям сам показывает подсказку «настройте параметры».
     */
    public PlannerParamsResponse getParams(Long userId) {
        return paramsRepository.findByUserId(userId)
                .map(paramsMapper::toResponse)
                .orElseGet(this::defaultParams);
    }

    /**
     * DTO с дефолтными (нулевыми) значениями для пользователя без сохранённых параметров.
     * id и timestamps остаются null — это сигнал «параметры ещё не сохранялись».
     */
    private PlannerParamsResponse defaultParams() {
        return PlannerParamsResponse.builder()
                .id(null)
                .initialCapital(BigDecimal.ZERO)
                .monthlySavings(BigDecimal.ZERO)
                .expectedReturn(BigDecimal.ZERO)
                .horizonYears(0)
                .createdAt(null)
                .updatedAt(null)
                .build();
    }

    /**
     * Создать или обновить параметры пользователя (upsert).
     * Если параметры уже есть — обновляем, иначе создаём новые.
     */
    @Transactional
    public PlannerParamsResponse saveOrUpdateParams(Long userId, PlannerParamsRequest request) {
        PlannerParams params = paramsRepository.findByUserId(userId)
                .orElse(null);

        if (params == null) {
            // Создаём новые параметры
            params = paramsMapper.toEntity(request, userId);
        } else {
            // Обновляем существующие
            paramsMapper.updateEntity(params, request);
        }

        params = paramsRepository.save(params);
        return paramsMapper.toResponse(params);
    }
}
