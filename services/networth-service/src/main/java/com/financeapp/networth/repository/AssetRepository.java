package com.financeapp.networth.repository;

import com.financeapp.networth.entity.Asset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Репозиторий активов.
 * Все запросы фильтруются по userId.
 */
public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByUserId(Long userId);

    Optional<Asset> findByUserIdAndId(Long userId, Long id);
}
