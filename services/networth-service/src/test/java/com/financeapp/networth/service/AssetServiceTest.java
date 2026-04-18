package com.financeapp.networth.service;

import com.financeapp.networth.dto.AssetRequest;
import com.financeapp.networth.dto.AssetResponse;
import com.financeapp.networth.entity.Asset;
import com.financeapp.networth.entity.AssetCategory;
import com.financeapp.networth.exception.AssetNotFoundException;
import com.financeapp.networth.mapper.AssetMapper;
import com.financeapp.networth.repository.AssetRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для AssetService.
 */
@ExtendWith(MockitoExtension.class)
class AssetServiceTest {

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private AssetMapper assetMapper;

    @InjectMocks
    private AssetService assetService;

    @Test
    @DisplayName("getAssets — возвращает список активов пользователя")
    void getAssets_returnsUserAssets() {
        Long userId = 1L;
        Asset asset = createAsset(1L, userId, "Вклад в Сбере", AssetCategory.DEPOSIT, "500000");
        AssetResponse response = createAssetResponse(1L, "Вклад в Сбере", AssetCategory.DEPOSIT, "500000");

        when(assetRepository.findByUserId(userId)).thenReturn(List.of(asset));
        when(assetMapper.toResponse(asset)).thenReturn(response);

        List<AssetResponse> result = assetService.getAssets(userId);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("Вклад в Сбере");
        assertThat(result.get(0).getValue()).isEqualByComparingTo("500000");
    }

    @Test
    @DisplayName("createAsset — создаёт актив и возвращает ответ")
    void createAsset_savesAndReturnsResponse() {
        Long userId = 1L;
        AssetRequest request = createAssetRequest("Квартира", AssetCategory.REAL_ESTATE, "15000000");
        Asset asset = createAsset(1L, userId, "Квартира", AssetCategory.REAL_ESTATE, "15000000");
        AssetResponse expectedResponse = createAssetResponse(1L, "Квартира", AssetCategory.REAL_ESTATE, "15000000");

        when(assetMapper.toEntity(request, userId)).thenReturn(asset);
        when(assetRepository.save(asset)).thenReturn(asset);
        when(assetMapper.toResponse(asset)).thenReturn(expectedResponse);

        AssetResponse result = assetService.createAsset(userId, request);

        assertThat(result.getName()).isEqualTo("Квартира");
        assertThat(result.getCategory()).isEqualTo(AssetCategory.REAL_ESTATE);
        verify(assetRepository).save(asset);
    }

    @Test
    @DisplayName("updateAsset — обновляет существующий актив")
    void updateAsset_updatesExistingAsset() {
        Long userId = 1L;
        Long assetId = 1L;
        AssetRequest request = createAssetRequest("Вклад обновлённый", AssetCategory.DEPOSIT, "600000");
        Asset existingAsset = createAsset(assetId, userId, "Вклад", AssetCategory.DEPOSIT, "500000");
        AssetResponse expectedResponse = createAssetResponse(assetId, "Вклад обновлённый", AssetCategory.DEPOSIT, "600000");

        when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.of(existingAsset));
        when(assetRepository.save(existingAsset)).thenReturn(existingAsset);
        when(assetMapper.toResponse(existingAsset)).thenReturn(expectedResponse);

        AssetResponse result = assetService.updateAsset(userId, assetId, request);

        assertThat(result.getName()).isEqualTo("Вклад обновлённый");
        verify(assetMapper).updateEntity(existingAsset, request);
        verify(assetRepository).save(existingAsset);
    }

    @Test
    @DisplayName("updateAsset — несуществующий актив бросает AssetNotFoundException")
    void updateAsset_notFound_throwsException() {
        Long userId = 1L;
        Long assetId = 999L;
        AssetRequest request = createAssetRequest("Тест", AssetCategory.OTHER, "100");

        when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> assetService.updateAsset(userId, assetId, request))
                .isInstanceOf(AssetNotFoundException.class);

        verify(assetRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteAsset — удаляет актив")
    void deleteAsset_deletesExistingAsset() {
        Long userId = 1L;
        Long assetId = 1L;
        Asset asset = createAsset(assetId, userId, "Вклад", AssetCategory.DEPOSIT, "500000");

        when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.of(asset));

        assetService.deleteAsset(userId, assetId);

        verify(assetRepository).delete(asset);
    }

    @Test
    @DisplayName("deleteAsset — несуществующий актив бросает AssetNotFoundException")
    void deleteAsset_notFound_throwsException() {
        Long userId = 1L;
        Long assetId = 999L;

        when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> assetService.deleteAsset(userId, assetId))
                .isInstanceOf(AssetNotFoundException.class);

        verify(assetRepository, never()).delete(any());
    }

    // ==================== Helpers ====================

    private AssetRequest createAssetRequest(String name, AssetCategory category, String value) {
        return AssetRequest.builder()
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .build();
    }

    private Asset createAsset(Long id, Long userId, String name, AssetCategory category, String value) {
        return Asset.builder()
                .id(id)
                .userId(userId)
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }

    private AssetResponse createAssetResponse(Long id, String name, AssetCategory category, String value) {
        return AssetResponse.builder()
                .id(id)
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }
}
