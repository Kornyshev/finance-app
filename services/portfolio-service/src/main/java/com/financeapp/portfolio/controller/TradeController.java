package com.financeapp.portfolio.controller;

import com.financeapp.portfolio.dto.ImportResultResponse;
import com.financeapp.portfolio.dto.TradeRequest;
import com.financeapp.portfolio.dto.TradeResponse;
import com.financeapp.portfolio.service.CsvImportService;
import com.financeapp.portfolio.service.TradeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Контроллер сделок.
 * userId берётся из заголовка X-User-Id, который проставляет API Gateway
 * после валидации JWT-токена.
 */
@RestController
@RequestMapping("/api/v1/portfolio/trades")
@RequiredArgsConstructor
public class TradeController {

    private final TradeService tradeService;
    private final CsvImportService csvImportService;

    @PostMapping
    public ResponseEntity<TradeResponse> createTrade(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody TradeRequest request) {
        TradeResponse response = tradeService.createTrade(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<Page<TradeResponse>> getTrades(
            @RequestHeader("X-User-Id") Long userId,
            @PageableDefault(size = 20, sort = "tradeDate") Pageable pageable) {
        return ResponseEntity.ok(tradeService.getTrades(userId, pageable));
    }

    @GetMapping("/{tradeId}")
    public ResponseEntity<TradeResponse> getTradeById(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long tradeId) {
        return ResponseEntity.ok(tradeService.getTradeById(userId, tradeId));
    }

    @PutMapping("/{tradeId}")
    public ResponseEntity<TradeResponse> updateTrade(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long tradeId,
            @Valid @RequestBody TradeRequest request) {
        return ResponseEntity.ok(tradeService.updateTrade(userId, tradeId, request));
    }

    @DeleteMapping("/{tradeId}")
    public ResponseEntity<Void> deleteTrade(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long tradeId) {
        tradeService.deleteTrade(userId, tradeId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Импорт сделок из CSV-файла.
     * Принимает multipart/form-data с файлом .csv.
     */
    @PostMapping("/import")
    public ResponseEntity<ImportResultResponse> importTrades(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam("file") MultipartFile file) {
        ImportResultResponse result = csvImportService.importTrades(userId, file);
        return ResponseEntity.ok(result);
    }
}
