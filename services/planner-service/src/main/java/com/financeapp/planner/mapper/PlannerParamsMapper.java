package com.financeapp.planner.mapper;

import com.financeapp.planner.dto.PlannerParamsRequest;
import com.financeapp.planner.dto.PlannerParamsResponse;
import com.financeapp.planner.entity.PlannerParams;
import org.springframework.stereotype.Component;

/**
 * Маппер: PlannerParams Entity ↔ DTO.
 * Преобразует запросы в сущности и обратно,
 * чтобы не возвращать Entity напрямую из контроллера.
 */
@Component
public class PlannerParamsMapper {

    public PlannerParams toEntity(PlannerParamsRequest request, Long userId) {
        return PlannerParams.builder()
                .userId(userId)
                .initialCapital(request.getInitialCapital())
                .monthlySavings(request.getMonthlySavings())
                .expectedReturn(request.getExpectedReturn())
                .horizonYears(request.getHorizonYears())
                .build();
    }

    public PlannerParamsResponse toResponse(PlannerParams entity) {
        return PlannerParamsResponse.builder()
                .id(entity.getId())
                .initialCapital(entity.getInitialCapital())
                .monthlySavings(entity.getMonthlySavings())
                .expectedReturn(entity.getExpectedReturn())
                .horizonYears(entity.getHorizonYears())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public void updateEntity(PlannerParams entity, PlannerParamsRequest request) {
        entity.setInitialCapital(request.getInitialCapital());
        entity.setMonthlySavings(request.getMonthlySavings());
        entity.setExpectedReturn(request.getExpectedReturn());
        entity.setHorizonYears(request.getHorizonYears());
    }
}
