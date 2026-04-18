package com.financeapp.portfolio.repository;

import com.financeapp.portfolio.entity.ImportHistory;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Репозиторий истории импорта CSV.
 */
public interface ImportHistoryRepository extends JpaRepository<ImportHistory, Long> {
}
