package com.financeapp.networth.controller;

import com.financeapp.networth.dto.AssetRequest;
import com.financeapp.networth.dto.AssetResponse;
import com.financeapp.networth.service.AssetService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Контроллер активов.
 * CRUD для ручных активов пользователя (вклады, недвижимость и т.д.).
 */
@RestController
@RequestMapping("/api/v1/networth/assets")
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;

    @GetMapping
    public ResponseEntity<List<AssetResponse>> getAssets(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(assetService.getAssets(userId));
    }

    @PostMapping
    public ResponseEntity<AssetResponse> createAsset(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody AssetRequest request) {
        AssetResponse response = assetService.createAsset(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{assetId}")
    public ResponseEntity<AssetResponse> updateAsset(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long assetId,
            @Valid @RequestBody AssetRequest request) {
        return ResponseEntity.ok(assetService.updateAsset(userId, assetId, request));
    }

    @DeleteMapping("/{assetId}")
    public ResponseEntity<Void> deleteAsset(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long assetId) {
        assetService.deleteAsset(userId, assetId);
        return ResponseEntity.noContent().build();
    }
}
