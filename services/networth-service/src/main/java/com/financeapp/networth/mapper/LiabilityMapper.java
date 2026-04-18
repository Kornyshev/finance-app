package com.financeapp.networth.mapper;

import com.financeapp.networth.dto.LiabilityRequest;
import com.financeapp.networth.dto.LiabilityResponse;
import com.financeapp.networth.entity.Liability;
import org.springframework.stereotype.Component;

/**
 * Маппер: Liability Entity ↔ DTO.
 */
@Component
public class LiabilityMapper {

    public Liability toEntity(LiabilityRequest request, Long userId) {
        return Liability.builder()
                .userId(userId)
                .name(request.getName())
                .category(request.getCategory())
                .value(request.getValue())
                .currency(request.getCurrency() != null ? request.getCurrency() : "RUB")
                .notes(request.getNotes())
                .build();
    }

    public LiabilityResponse toResponse(Liability entity) {
        return LiabilityResponse.builder()
                .id(entity.getId())
                .name(entity.getName())
                .category(entity.getCategory())
                .value(entity.getValue())
                .currency(entity.getCurrency())
                .notes(entity.getNotes())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public void updateEntity(Liability entity, LiabilityRequest request) {
        entity.setName(request.getName());
        entity.setCategory(request.getCategory());
        entity.setValue(request.getValue());
        if (request.getCurrency() != null) {
            entity.setCurrency(request.getCurrency());
        }
        entity.setNotes(request.getNotes());
    }
}
