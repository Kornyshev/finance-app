package com.financeapp.networth.repository;

import com.financeapp.networth.entity.Liability;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Репозиторий обязательств.
 * Все запросы фильтруются по userId.
 */
public interface LiabilityRepository extends JpaRepository<Liability, Long> {

    List<Liability> findByUserId(Long userId);

    Optional<Liability> findByUserIdAndId(Long userId, Long id);
}
