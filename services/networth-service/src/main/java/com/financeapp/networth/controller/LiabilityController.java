package com.financeapp.networth.controller;

import com.financeapp.networth.dto.LiabilityRequest;
import com.financeapp.networth.dto.LiabilityResponse;
import com.financeapp.networth.service.LiabilityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Контроллер обязательств.
 * CRUD для обязательств пользователя (ипотека, кредиты и т.д.).
 */
@RestController
@RequestMapping("/api/v1/networth/liabilities")
@RequiredArgsConstructor
public class LiabilityController {

    private final LiabilityService liabilityService;

    @GetMapping
    public ResponseEntity<List<LiabilityResponse>> getLiabilities(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(liabilityService.getLiabilities(userId));
    }

    @PostMapping
    public ResponseEntity<LiabilityResponse> createLiability(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody LiabilityRequest request) {
        LiabilityResponse response = liabilityService.createLiability(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{liabilityId}")
    public ResponseEntity<LiabilityResponse> updateLiability(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long liabilityId,
            @Valid @RequestBody LiabilityRequest request) {
        return ResponseEntity.ok(liabilityService.updateLiability(userId, liabilityId, request));
    }

    @DeleteMapping("/{liabilityId}")
    public ResponseEntity<Void> deleteLiability(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long liabilityId) {
        liabilityService.deleteLiability(userId, liabilityId);
        return ResponseEntity.noContent().build();
    }
}
