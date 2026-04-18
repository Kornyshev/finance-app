package com.financeapp.networth.service;

import com.financeapp.networth.dto.NetWorthSnapshotResponse;
import com.financeapp.networth.dto.NetWorthSummaryResponse;
import com.financeapp.networth.entity.NetWorthSnapshot;
import com.financeapp.networth.repository.NetWorthSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Сервис управления снэпшотами Net Worth.
 * Создаёт снэпшоты текущего состояния и предоставляет историю.
 */
@Service
@RequiredArgsConstructor
public class SnapshotService {

    private final NetWorthSnapshotRepository snapshotRepository;
    private final NetWorthCalculationService calculationService;

    /**
     * Создать снэпшот текущего Net Worth.
     * Рассчитывает сводку, сохраняет в БД с текущей датой.
     */
    @Transactional
    public NetWorthSnapshotResponse createSnapshot(Long userId) {
        // Рассчитываем текущий Net Worth
        NetWorthSummaryResponse summary = calculationService.calculateNetWorth(userId);

        NetWorthSnapshot snapshot = NetWorthSnapshot.builder()
                .userId(userId)
                .snapshotDate(LocalDate.now())
                .totalAssets(summary.getTotalAssetsWithPortfolio())
                .totalLiabilities(summary.getTotalLiabilities())
                .netWorth(summary.getNetWorth())
                .portfolioValue(summary.getPortfolioValue())
                .build();

        snapshot = snapshotRepository.save(snapshot);
        return toResponse(snapshot);
    }

    /**
     * Получить историю снэпшотов для построения графика.
     * Сортировка по дате (от старых к новым).
     */
    public List<NetWorthSnapshotResponse> getHistory(Long userId) {
        return snapshotRepository.findByUserIdOrderBySnapshotDateAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    private NetWorthSnapshotResponse toResponse(NetWorthSnapshot snapshot) {
        return NetWorthSnapshotResponse.builder()
                .id(snapshot.getId())
                .snapshotDate(snapshot.getSnapshotDate())
                .totalAssets(snapshot.getTotalAssets())
                .totalLiabilities(snapshot.getTotalLiabilities())
                .netWorth(snapshot.getNetWorth())
                .portfolioValue(snapshot.getPortfolioValue())
                .createdAt(snapshot.getCreatedAt())
                .build();
    }
}
