package com.financeapp.networth.service;

import com.financeapp.networth.dto.NetWorthSummaryResponse;
import com.financeapp.networth.dto.PortfolioSummaryResponse;
import com.financeapp.networth.entity.Asset;
import com.financeapp.networth.entity.AssetCategory;
import com.financeapp.networth.entity.Liability;
import com.financeapp.networth.entity.LiabilityCategory;
import com.financeapp.networth.repository.AssetRepository;
import com.financeapp.networth.repository.LiabilityRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для NetWorthCalculationService.
 * RestClient мокается для изоляции от portfolio-service.
 */
@ExtendWith(MockitoExtension.class)
class NetWorthCalculationServiceTest {

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private LiabilityRepository liabilityRepository;

    @Mock
    private RestClient portfolioRestClient;

    @InjectMocks
    private NetWorthCalculationService calculationService;

    @Test
    @DisplayName("calculateNetWorth — активы + портфель - обязательства")
    void calculateNetWorth_fullCalculation() {
        Long userId = 1L;

        // Ручные активы: вклад 500K + квартира 15M = 15.5M
        List<Asset> assets = List.of(
                createAsset("Вклад", AssetCategory.DEPOSIT, "500000"),
                createAsset("Квартира", AssetCategory.REAL_ESTATE, "15000000")
        );
        when(assetRepository.findByUserId(userId)).thenReturn(assets);

        // Обязательства: ипотека 5M
        List<Liability> liabilities = List.of(
                createLiability("Ипотека", LiabilityCategory.MORTGAGE, "5000000")
        );
        when(liabilityRepository.findByUserId(userId)).thenReturn(liabilities);

        // Портфель: мокаем REST-вызов — возвращаем 2M
        mockPortfolioRestClient(new BigDecimal("2000000"));

        NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

        // totalAssets = 500K + 15M = 15.5M
        assertThat(result.getTotalAssets()).isEqualByComparingTo("15500000");
        // portfolioValue = 2M
        assertThat(result.getPortfolioValue()).isEqualByComparingTo("2000000");
        // totalAssetsWithPortfolio = 15.5M + 2M = 17.5M
        assertThat(result.getTotalAssetsWithPortfolio()).isEqualByComparingTo("17500000");
        // totalLiabilities = 5M
        assertThat(result.getTotalLiabilities()).isEqualByComparingTo("5000000");
        // netWorth = 17.5M - 5M = 12.5M
        assertThat(result.getNetWorth()).isEqualByComparingTo("12500000");
        assertThat(result.getNumberOfAssets()).isEqualTo(2);
        assertThat(result.getNumberOfLiabilities()).isEqualTo(1);
    }

    @Test
    @DisplayName("calculateNetWorth — пустые активы и обязательства, портфель недоступен")
    void calculateNetWorth_emptyData_portfolioUnavailable() {
        Long userId = 1L;

        when(assetRepository.findByUserId(userId)).thenReturn(Collections.emptyList());
        when(liabilityRepository.findByUserId(userId)).thenReturn(Collections.emptyList());

        // Портфель недоступен — REST-вызов бросит исключение
        mockPortfolioRestClientFailure();

        NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

        assertThat(result.getTotalAssets()).isEqualByComparingTo("0");
        assertThat(result.getPortfolioValue()).isEqualByComparingTo("0");
        assertThat(result.getTotalAssetsWithPortfolio()).isEqualByComparingTo("0");
        assertThat(result.getTotalLiabilities()).isEqualByComparingTo("0");
        assertThat(result.getNetWorth()).isEqualByComparingTo("0");
        assertThat(result.getNumberOfAssets()).isEqualTo(0);
        assertThat(result.getNumberOfLiabilities()).isEqualTo(0);
    }

    @Test
    @DisplayName("calculateNetWorth — только обязательства → отрицательный Net Worth")
    void calculateNetWorth_onlyLiabilities_negativeNetWorth() {
        Long userId = 1L;

        when(assetRepository.findByUserId(userId)).thenReturn(Collections.emptyList());

        List<Liability> liabilities = List.of(
                createLiability("Кредит", LiabilityCategory.LOAN, "300000")
        );
        when(liabilityRepository.findByUserId(userId)).thenReturn(liabilities);

        // Портфель недоступен
        mockPortfolioRestClientFailure();

        NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

        assertThat(result.getNetWorth()).isEqualByComparingTo("-300000");
    }

    @Test
    @DisplayName("calculateNetWorth — portfolio-service вернул null totalValue → portfolioValue = 0")
    void calculateNetWorth_portfolioNullValue_treatsAsZero() {
        Long userId = 1L;

        List<Asset> assets = List.of(
                createAsset("Наличные", AssetCategory.CASH, "100000")
        );
        when(assetRepository.findByUserId(userId)).thenReturn(assets);
        when(liabilityRepository.findByUserId(userId)).thenReturn(Collections.emptyList());

        // Портфель вернул null totalValue (нет позиций с ценами)
        mockPortfolioRestClient(null);

        NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

        assertThat(result.getPortfolioValue()).isEqualByComparingTo("0");
        assertThat(result.getNetWorth()).isEqualByComparingTo("100000");
    }

    // ==================== Helpers ====================

    private Asset createAsset(String name, AssetCategory category, String value) {
        return Asset.builder()
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }

    private Liability createLiability(String name, LiabilityCategory category, String value) {
        return Liability.builder()
                .name(name)
                .category(category)
                .value(new BigDecimal(value))
                .currency("RUB")
                .build();
    }

    @SuppressWarnings("unchecked")
    private void mockPortfolioRestClient(BigDecimal totalValue) {
        PortfolioSummaryResponse summary = PortfolioSummaryResponse.builder()
                .totalValue(totalValue)
                .build();

        RestClient.RequestHeadersUriSpec requestHeadersUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec requestHeadersSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(portfolioRestClient.get()).thenReturn(requestHeadersUriSpec);
        when(requestHeadersUriSpec.uri(anyString())).thenReturn(requestHeadersSpec);
        when(requestHeadersSpec.header(anyString(), anyString())).thenReturn(requestHeadersSpec);
        when(requestHeadersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PortfolioSummaryResponse.class)).thenReturn(summary);
    }

    @SuppressWarnings("unchecked")
    private void mockPortfolioRestClientFailure() {
        RestClient.RequestHeadersUriSpec requestHeadersUriSpec = mock(RestClient.RequestHeadersUriSpec.class);

        when(portfolioRestClient.get()).thenReturn(requestHeadersUriSpec);
        when(requestHeadersUriSpec.uri(anyString())).thenThrow(new RuntimeException("Connection refused"));
    }
}
