package com.financeapp.networth.service;

import com.financeapp.networth.dto.NetWorthSnapshotResponse;
import com.financeapp.networth.dto.NetWorthSummaryResponse;
import com.financeapp.networth.entity.NetWorthSnapshot;
import com.financeapp.networth.repository.NetWorthSnapshotRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для SnapshotService.
 */
@ExtendWith(MockitoExtension.class)
class SnapshotServiceTest {

    @Mock
    private NetWorthSnapshotRepository snapshotRepository;

    @Mock
    private NetWorthCalculationService calculationService;

    @InjectMocks
    private SnapshotService snapshotService;

    @Test
    @DisplayName("createSnapshot — создаёт снэпшот на основе текущего расчёта")
    void createSnapshot_calculatesAndSaves() {
        Long userId = 1L;

        NetWorthSummaryResponse summary = NetWorthSummaryResponse.builder()
                .totalAssets(new BigDecimal("15500000"))
                .portfolioValue(new BigDecimal("2000000"))
                .totalAssetsWithPortfolio(new BigDecimal("17500000"))
                .totalLiabilities(new BigDecimal("5000000"))
                .netWorth(new BigDecimal("12500000"))
                .numberOfAssets(2)
                .numberOfLiabilities(1)
                .build();
        when(calculationService.calculateNetWorth(userId)).thenReturn(summary);

        NetWorthSnapshot savedSnapshot = NetWorthSnapshot.builder()
                .id(1L)
                .userId(userId)
                .snapshotDate(LocalDate.now())
                .totalAssets(new BigDecimal("17500000"))
                .totalLiabilities(new BigDecimal("5000000"))
                .netWorth(new BigDecimal("12500000"))
                .portfolioValue(new BigDecimal("2000000"))
                .createdAt(LocalDateTime.now())
                .build();
        when(snapshotRepository.save(any(NetWorthSnapshot.class))).thenReturn(savedSnapshot);

        NetWorthSnapshotResponse result = snapshotService.createSnapshot(userId);

        assertThat(result.getNetWorth()).isEqualByComparingTo("12500000");
        assertThat(result.getTotalAssets()).isEqualByComparingTo("17500000");
        assertThat(result.getPortfolioValue()).isEqualByComparingTo("2000000");

        // Проверяем, что сохраняется правильный снэпшот
        ArgumentCaptor<NetWorthSnapshot> captor = ArgumentCaptor.forClass(NetWorthSnapshot.class);
        verify(snapshotRepository).save(captor.capture());
        NetWorthSnapshot captured = captor.getValue();
        assertThat(captured.getUserId()).isEqualTo(userId);
        assertThat(captured.getSnapshotDate()).isEqualTo(LocalDate.now());
        assertThat(captured.getTotalAssets()).isEqualByComparingTo("17500000");
    }

    @Test
    @DisplayName("getHistory — возвращает отсортированный список снэпшотов")
    void getHistory_returnsSortedSnapshots() {
        Long userId = 1L;

        List<NetWorthSnapshot> snapshots = List.of(
                createSnapshot(1L, userId, LocalDate.of(2026, 1, 1), "10000000"),
                createSnapshot(2L, userId, LocalDate.of(2026, 2, 1), "11000000"),
                createSnapshot(3L, userId, LocalDate.of(2026, 3, 1), "12500000")
        );
        when(snapshotRepository.findByUserIdOrderBySnapshotDateAsc(userId)).thenReturn(snapshots);

        List<NetWorthSnapshotResponse> result = snapshotService.getHistory(userId);

        assertThat(result).hasSize(3);
        // Проверяем порядок (от старых к новым)
        assertThat(result.get(0).getSnapshotDate()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(result.get(2).getSnapshotDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        // Проверяем рост Net Worth
        assertThat(result.get(2).getNetWorth()).isGreaterThan(result.get(0).getNetWorth());
    }

    @Test
    @DisplayName("getHistory — пустая история")
    void getHistory_emptyList() {
        Long userId = 1L;

        when(snapshotRepository.findByUserIdOrderBySnapshotDateAsc(userId)).thenReturn(List.of());

        List<NetWorthSnapshotResponse> result = snapshotService.getHistory(userId);

        assertThat(result).isEmpty();
    }

    // ==================== Helpers ====================

    private NetWorthSnapshot createSnapshot(Long id, Long userId, LocalDate date, String netWorth) {
        return NetWorthSnapshot.builder()
                .id(id)
                .userId(userId)
                .snapshotDate(date)
                .totalAssets(new BigDecimal(netWorth))
                .totalLiabilities(BigDecimal.ZERO)
                .netWorth(new BigDecimal(netWorth))
                .portfolioValue(BigDecimal.ZERO)
                .createdAt(LocalDateTime.now())
                .build();
    }
}
