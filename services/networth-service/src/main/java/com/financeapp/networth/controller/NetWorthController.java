package com.financeapp.networth.controller;

import com.financeapp.networth.dto.NetWorthSnapshotResponse;
import com.financeapp.networth.dto.NetWorthSummaryResponse;
import com.financeapp.networth.service.NetWorthCalculationService;
import com.financeapp.networth.service.SnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Контроллер Net Worth — сводка и история.
 */
@RestController
@RequestMapping("/api/v1/networth")
@RequiredArgsConstructor
public class NetWorthController {

    private final NetWorthCalculationService calculationService;
    private final SnapshotService snapshotService;

    /**
     * Текущая сводка: активы, обязательства, чистая стоимость.
     */
    @GetMapping("/summary")
    public ResponseEntity<NetWorthSummaryResponse> getSummary(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(calculationService.calculateNetWorth(userId));
    }

    /**
     * Создать снэпшот текущего Net Worth (для истории).
     */
    @PostMapping("/snapshots")
    public ResponseEntity<NetWorthSnapshotResponse> createSnapshot(
            @RequestHeader("X-User-Id") Long userId) {
        NetWorthSnapshotResponse snapshot = snapshotService.createSnapshot(userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(snapshot);
    }

    /**
     * История Net Worth (для графика динамики).
     */
    @GetMapping("/history")
    public ResponseEntity<List<NetWorthSnapshotResponse>> getHistory(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(snapshotService.getHistory(userId));
    }
}
