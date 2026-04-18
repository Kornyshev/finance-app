package com.financeapp.planner.service;

import com.financeapp.planner.dto.PlannerParamsRequest;
import com.financeapp.planner.dto.PlannerParamsResponse;
import com.financeapp.planner.entity.PlannerParams;
import com.financeapp.planner.exception.PlannerParamsNotFoundException;
import com.financeapp.planner.mapper.PlannerParamsMapper;
import com.financeapp.planner.repository.PlannerParamsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
     * Бросает PlannerParamsNotFoundException, если параметры не найдены.
     */
    public PlannerParamsResponse getParams(Long userId) {
        PlannerParams params = paramsRepository.findByUserId(userId)
                .orElseThrow(() -> new PlannerParamsNotFoundException(userId));
        return paramsMapper.toResponse(params);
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
