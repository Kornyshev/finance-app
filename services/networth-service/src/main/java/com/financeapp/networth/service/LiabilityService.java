package com.financeapp.networth.service;

import com.financeapp.networth.dto.LiabilityRequest;
import com.financeapp.networth.dto.LiabilityResponse;
import com.financeapp.networth.entity.Liability;
import com.financeapp.networth.exception.LiabilityNotFoundException;
import com.financeapp.networth.mapper.LiabilityMapper;
import com.financeapp.networth.repository.LiabilityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Сервис управления обязательствами.
 * CRUD-операции для обязательств пользователя.
 */
@Service
@RequiredArgsConstructor
public class LiabilityService {

    private final LiabilityRepository liabilityRepository;
    private final LiabilityMapper liabilityMapper;

    /**
     * Получить все обязательства пользователя.
     */
    public List<LiabilityResponse> getLiabilities(Long userId) {
        return liabilityRepository.findByUserId(userId).stream()
                .map(liabilityMapper::toResponse)
                .toList();
    }

    /**
     * Создать новое обязательство.
     */
    @Transactional
    public LiabilityResponse createLiability(Long userId, LiabilityRequest request) {
        Liability liability = liabilityMapper.toEntity(request, userId);
        liability = liabilityRepository.save(liability);
        return liabilityMapper.toResponse(liability);
    }

    /**
     * Обновить обязательство.
     */
    @Transactional
    public LiabilityResponse updateLiability(Long userId, Long liabilityId, LiabilityRequest request) {
        Liability liability = liabilityRepository.findByUserIdAndId(userId, liabilityId)
                .orElseThrow(() -> new LiabilityNotFoundException(liabilityId));
        liabilityMapper.updateEntity(liability, request);
        liability = liabilityRepository.save(liability);
        return liabilityMapper.toResponse(liability);
    }

    /**
     * Удалить обязательство.
     */
    @Transactional
    public void deleteLiability(Long userId, Long liabilityId) {
        Liability liability = liabilityRepository.findByUserIdAndId(userId, liabilityId)
                .orElseThrow(() -> new LiabilityNotFoundException(liabilityId));
        liabilityRepository.delete(liability);
    }
}
