package com.financeapp.portfolio.repository;

import com.financeapp.portfolio.entity.PortfolioPosition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Репозиторий позиций портфеля.
 * Позиция — кэш, пересчитываемый из сделок.
 */
public interface PortfolioPositionRepository extends JpaRepository<PortfolioPosition, Long> {

    List<PortfolioPosition> findByUserId(Long userId);

    Optional<PortfolioPosition> findByUserIdAndTicker(Long userId, String ticker);

    void deleteByUserIdAndTicker(Long userId, String ticker);

    /** Найти все позиции по тикеру (все пользователи) — для обновления цен из Kafka */
    List<PortfolioPosition> findByTicker(String ticker);
}
