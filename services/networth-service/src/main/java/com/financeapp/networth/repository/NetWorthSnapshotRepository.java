package com.financeapp.networth.repository;

import com.financeapp.networth.entity.NetWorthSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Репозиторий снэпшотов Net Worth.
 * Снэпшоты отсортированы по дате для построения графика.
 */
public interface NetWorthSnapshotRepository extends JpaRepository<NetWorthSnapshot, Long> {

    List<NetWorthSnapshot> findByUserIdOrderBySnapshotDateAsc(Long userId);
}
