package com.financeapp.networth.service;

import com.financeapp.networth.dto.AssetRequest;
import com.financeapp.networth.dto.AssetResponse;
import com.financeapp.networth.entity.Asset;
import com.financeapp.networth.exception.AssetNotFoundException;
import com.financeapp.networth.mapper.AssetMapper;
import com.financeapp.networth.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Сервис управления активами.
 * CRUD-операции для ручных активов пользователя.
 */
@Service
@RequiredArgsConstructor
public class AssetService {

    private final AssetRepository assetRepository;
    private final AssetMapper assetMapper;

    /**
     * Получить все активы пользователя.
     */
    public List<AssetResponse> getAssets(Long userId) {
        return assetRepository.findByUserId(userId).stream()
                .map(assetMapper::toResponse)
                .toList();
    }

    /**
     * Создать новый актив.
     */
    @Transactional
    public AssetResponse createAsset(Long userId, AssetRequest request) {
        Asset asset = assetMapper.toEntity(request, userId);
        asset = assetRepository.save(asset);
        return assetMapper.toResponse(asset);
    }

    /**
     * Обновить актив.
     */
    @Transactional
    public AssetResponse updateAsset(Long userId, Long assetId, AssetRequest request) {
        Asset asset = assetRepository.findByUserIdAndId(userId, assetId)
                .orElseThrow(() -> new AssetNotFoundException(assetId));
        assetMapper.updateEntity(asset, request);
        asset = assetRepository.save(asset);
        return assetMapper.toResponse(asset);
    }

    /**
     * Удалить актив.
     */
    @Transactional
    public void deleteAsset(Long userId, Long assetId) {
        Asset asset = assetRepository.findByUserIdAndId(userId, assetId)
                .orElseThrow(() -> new AssetNotFoundException(assetId));
        assetRepository.delete(asset);
    }
}
