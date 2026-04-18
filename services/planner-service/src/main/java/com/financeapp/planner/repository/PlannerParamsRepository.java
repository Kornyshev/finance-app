package com.financeapp.planner.repository;

import com.financeapp.planner.entity.PlannerParams;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Репозиторий параметров планировщика.
 * Один набор параметров на пользователя.
 */
public interface PlannerParamsRepository extends JpaRepository<PlannerParams, Long> {

    Optional<PlannerParams> findByUserId(Long userId);
}
