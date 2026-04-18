package com.financeapp.networth.service;

import com.financeapp.networth.dto.LiabilityRequest;
import com.financeapp.networth.dto.LiabilityResponse;
import com.financeapp.networth.entity.Liability;
import com.financeapp.networth.entity.LiabilityCategory;
import com.financeapp.networth.exception.LiabilityNotFoundException;
import com.financeapp.networth.mapper.LiabilityMapper;
import com.financeapp.networth.repository.LiabilityRepository;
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
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для LiabilityService.
 */
@ExtendWith(MockitoExtension.class)
class LiabilityServiceTest {

    @Mock
    private LiabilityRepository liabilityRepository;

    @Mock
    private LiabilityMapper liabilityMapper;

    @InjectMocks
    private LiabilityService liabilityService;

    @Test
    @DisplayName("getLiabilities — возвращает список обязательств пользователя")
    void getLiabilities_returnsUserLiabilities() {
        Long userId = 1L;
        Liability liability = createLiability(1L, userId, "Ипотека", LiabilityCategory.MORTGAGE, "5000000");
        LiabilityResponse response = createLiabilityResponse(1L, "Ипотека", LiabilityCategory.MORTGAGE, "5000000");

        when(liabilityRepository.findByUserId(userId)).thenReturn(List.of(liability));
        when(liabilityMapper.toResponse(liability)).thenReturn(response);

        List<LiabilityResponse> result = liabilityService.getLiabilities(userId);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("Ипотека");
    }

    @Test
    @DisplayName("createLiability — создаёт обязательство")
    void createLiability_savesAndReturns() {
        Long userId = 1L;
        LiabilityRequest request = createLiabilityRequest("Автокредит", LiabilityCategory.LOAN, "800000");
        Liability liability = createLiability(1L, userId, "Автокредит", LiabilityCategory.LOAN, "800000");
        LiabilityResponse expected = createLiabilityResponse(1L, "Автокредит", LiabilityCategory.LOAN, "800000");

        when(liabilityMapper.toEntity(request, userId)).thenReturn(liability);
        when(liabilityRepository.save(liability)).thenReturn(liability);
        when(liabilityMapper.toResponse(liability)).thenReturn(expected);

        LiabilityResponse result = liabilityService.createLiability(userId, request);

        assertThat(result.getName()).isEqualTo("Автокредит");
        verify(liabilityRepository).save(liability);
    }

    @Test
    @DisplayName("updateLiability — несуществующее обязательство бросает LiabilityNotFoundException")
    void updateLiability_notFound_throwsException() {
        Long userId = 1L;
        Long liabilityId = 999L;
        LiabilityRequest request = createLiabilityRequest("Тест", LiabilityCategory.OTHER, "100");

        when(liabilityRepository.findByUserIdAndId(userId, liabilityId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> liabilityService.updateLiability(userId, liabilityId, request))
                .isInstanceOf(LiabilityNotFoundException.class);

        verify(liabilityRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteLiability — удаляет обязательство")
    void deleteLiability_deletesExisting() {
        Long userId = 1L;
        Long liabilityId = 1L;
        Liability liability = createLiability(liabilityId, userId, "Долг", LiabilityCategory.DEBT, "50000");

        when(liabilityRepository.findByUserIdAndId(userId, liabilityId)).thenReturn(Optional.of(liability));

        liabilityService.deleteLiability(userId, liabilityId);

        verify(liabilityRepository).delete(liability);
    }

    // ==================== Helpers ====================

    private LiabilityRequest createLiabilityRequest(String name, LiabilityCategory category, String value) {
        return LiabilityRequest.builder()
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .build();
    }

    private Liability createLiability(Long id, Long userId, String name, LiabilityCategory category, String value) {
        return Liability.builder()
                .id(id)
                .userId(userId)
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }

    private LiabilityResponse createLiabilityResponse(Long id, String name, LiabilityCategory category, String value) {
        return LiabilityResponse.builder()
                .id(id)
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }
}
