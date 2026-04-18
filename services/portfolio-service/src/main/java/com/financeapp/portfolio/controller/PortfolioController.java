package com.financeapp.portfolio.controller;

import com.financeapp.portfolio.dto.AllocationResponse;
import com.financeapp.portfolio.dto.PnlResponse;
import com.financeapp.portfolio.dto.PortfolioPositionResponse;
import com.financeapp.portfolio.dto.PortfolioSummaryResponse;
import com.financeapp.portfolio.service.PortfolioQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Контроллер портфеля.
 * Предоставляет read-only доступ к позициям, сводке, распределению и P&L.
 */
@RestController
@RequestMapping("/api/v1/portfolio")
@RequiredArgsConstructor
public class PortfolioController {

    private final PortfolioQueryService portfolioQueryService;

    @GetMapping("/positions")
    public ResponseEntity<List<PortfolioPositionResponse>> getPositions(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(portfolioQueryService.getPositions(userId));
    }

    @GetMapping("/summary")
    public ResponseEntity<PortfolioSummaryResponse> getSummary(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(portfolioQueryService.getSummary(userId));
    }

    /** Распределение по типам инструментов — данные для круговой диаграммы */
    @GetMapping("/allocation")
    public ResponseEntity<AllocationResponse> getAllocation(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(portfolioQueryService.getAllocation(userId));
    }

    /** P&L по позициям — данные для столбчатой диаграммы */
    @GetMapping("/pnl")
    public ResponseEntity<PnlResponse> getPnl(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(portfolioQueryService.getPnl(userId));
    }
}
