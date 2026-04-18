package com.financeapp.networth.service;

import com.financeapp.networth.dto.NetWorthSummaryResponse;
import com.financeapp.networth.dto.PortfolioSummaryResponse;
import com.financeapp.networth.entity.Asset;
import com.financeapp.networth.entity.Liability;
import com.financeapp.networth.repository.AssetRepository;
import com.financeapp.networth.repository.LiabilityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;

/**
 * Сервис расчёта чистой стоимости.
 * Агрегация: ручные активы + стоимость портфеля (REST → portfolio-service) - обязательства.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NetWorthCalculationService {

    private final AssetRepository assetRepository;
    private final LiabilityRepository liabilityRepository;
    private final RestClient portfolioRestClient;

    /**
     * Рассчитать чистую стоимость пользователя.
     * Формула: Net Worth = (ручные активы + портфель) - обязательства
     */
    public NetWorthSummaryResponse calculateNetWorth(Long userId) {
        // 1. Сумма ручных активов
        List<Asset> assets = assetRepository.findByUserId(userId);
        BigDecimal totalAssets = assets.stream()
                .map(Asset::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 2. Стоимость портфеля (REST-вызов к portfolio-service)
        BigDecimal portfolioValue = fetchPortfolioValue(userId);

        // 3. Сумма обязательств
        List<Liability> liabilities = liabilityRepository.findByUserId(userId);
        BigDecimal totalLiabilities = liabilities.stream()
                .map(Liability::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 4. Агрегация
        BigDecimal totalAssetsWithPortfolio = totalAssets.add(portfolioValue);
        BigDecimal netWorth = totalAssetsWithPortfolio.subtract(totalLiabilities);

        return NetWorthSummaryResponse.builder()
                .totalAssets(totalAssets)
                .portfolioValue(portfolioValue)
                .totalAssetsWithPortfolio(totalAssetsWithPortfolio)
                .totalLiabilities(totalLiabilities)
                .netWorth(netWorth)
                .numberOfAssets(assets.size())
                .numberOfLiabilities(liabilities.size())
                .build();
    }

    /**
     * Получить стоимость портфеля из portfolio-service.
     * Если portfolio-service недоступен — возвращаем 0 (graceful degradation).
     */
    BigDecimal fetchPortfolioValue(Long userId) {
        try {
            PortfolioSummaryResponse summary = portfolioRestClient.get()
                    .uri("/api/v1/portfolio/summary")
                    .header("X-User-Id", userId.toString())
                    .retrieve()
                    .body(PortfolioSummaryResponse.class);

            if (summary != null && summary.getTotalValue() != null) {
                return summary.getTotalValue();
            }
        } catch (Exception e) {
            log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
                    userId, e.getMessage());
        }
        return BigDecimal.ZERO;
    }
}
