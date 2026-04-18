package com.financeapp.networth.mapper;

import com.financeapp.networth.dto.AssetRequest;
import com.financeapp.networth.dto.AssetResponse;
import com.financeapp.networth.entity.Asset;
import org.springframework.stereotype.Component;

/**
 * Маппер: Asset Entity ↔ DTO.
 */
@Component
public class AssetMapper {

    public Asset toEntity(AssetRequest request, Long userId) {
        return Asset.builder()
                .userId(userId)
                .name(request.getName())
                .category(request.getCategory())
                .value(request.getValue())
                .currency(request.getCurrency() != null ? request.getCurrency() : "RUB")
                .notes(request.getNotes())
                .build();
    }

    public AssetResponse toResponse(Asset entity) {
        return AssetResponse.builder()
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

    public void updateEntity(Asset entity, AssetRequest request) {
        entity.setName(request.getName());
        entity.setCategory(request.getCategory());
        entity.setValue(request.getValue());
        if (request.getCurrency() != null) {
            entity.setCurrency(request.getCurrency());
        }
        entity.setNotes(request.getNotes());
    }
}
