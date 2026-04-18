package com.financeapp.portfolio.service;

import com.financeapp.portfolio.dto.AllocationResponse;
import com.financeapp.portfolio.dto.PnlResponse;
import com.financeapp.portfolio.dto.PortfolioPositionResponse;
import com.financeapp.portfolio.dto.PortfolioSummaryResponse;
import com.financeapp.portfolio.entity.Instrument;
import com.financeapp.portfolio.entity.InstrumentType;
import com.financeapp.portfolio.entity.PortfolioPosition;
import com.financeapp.portfolio.repository.InstrumentRepository;
import com.financeapp.portfolio.repository.PortfolioPositionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для чтения портфельных данных.
 * Отделён от CalculationService: один считает, другой читает.
 */
@Service
@RequiredArgsConstructor
public class PortfolioQueryService {

    private final PortfolioPositionRepository positionRepository;
    private final InstrumentRepository instrumentRepository;

    /**
     * Получить все позиции пользователя.
     */
    public List<PortfolioPositionResponse> getPositions(Long userId) {
        return positionRepository.findByUserId(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Получить сводку по портфелю.
     */
    public PortfolioSummaryResponse getSummary(Long userId) {
        List<PortfolioPosition> positions = positionRepository.findByUserId(userId);

        BigDecimal totalInvested = BigDecimal.ZERO;
        BigDecimal totalValue = BigDecimal.ZERO;
        boolean hasCurrentPrices = false;

        for (PortfolioPosition pos : positions) {
            totalInvested = totalInvested.add(pos.getTotalInvested());
            if (pos.getCurrentValue() != null) {
                totalValue = totalValue.add(pos.getCurrentValue());
                hasCurrentPrices = true;
            }
        }

        BigDecimal unrealizedPnl = null;
        BigDecimal unrealizedPnlPercent = null;

        if (hasCurrentPrices) {
            unrealizedPnl = totalValue.subtract(totalInvested);
            if (totalInvested.compareTo(BigDecimal.ZERO) != 0) {
                unrealizedPnlPercent = unrealizedPnl
                        .divide(totalInvested, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100));
            }
        }

        return PortfolioSummaryResponse.builder()
                .totalInvested(totalInvested)
                .totalValue(hasCurrentPrices ? totalValue : null)
                .unrealizedPnl(unrealizedPnl)
                .unrealizedPnlPercent(unrealizedPnlPercent)
                .numberOfPositions(positions.size())
                .build();
    }

    /**
     * Получить распределение портфеля по типам инструментов (для круговой диаграммы).
     * Использует totalInvested если currentValue недоступна.
     */
    public AllocationResponse getAllocation(Long userId) {
        List<PortfolioPosition> positions = positionRepository.findByUserId(userId);

        // Группируем по типу инструмента
        Map<InstrumentType, List<PortfolioPosition>> byType = positions.stream()
                .collect(Collectors.groupingBy(PortfolioPosition::getInstrumentType));

        BigDecimal totalValue = BigDecimal.ZERO;
        List<AllocationResponse.AllocationItem> items = new ArrayList<>();

        for (Map.Entry<InstrumentType, List<PortfolioPosition>> entry : byType.entrySet()) {
            BigDecimal typeValue = BigDecimal.ZERO;
            for (PortfolioPosition pos : entry.getValue()) {
                // Используем currentValue если есть, иначе totalInvested
                BigDecimal posValue = pos.getCurrentValue() != null
                        ? pos.getCurrentValue() : pos.getTotalInvested();
                typeValue = typeValue.add(posValue);
            }
            totalValue = totalValue.add(typeValue);
            items.add(AllocationResponse.AllocationItem.builder()
                    .instrumentType(entry.getKey())
                    .value(typeValue)
                    .positionCount(entry.getValue().size())
                    .build());
        }

        // Вычисляем проценты
        for (AllocationResponse.AllocationItem item : items) {
            if (totalValue.compareTo(BigDecimal.ZERO) != 0) {
                item.setPercent(item.getValue()
                        .divide(totalValue, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100))
                        .setScale(2, RoundingMode.HALF_UP));
            } else {
                item.setPercent(BigDecimal.ZERO);
            }
        }

        return AllocationResponse.builder()
                .items(items)
                .totalValue(totalValue)
                .build();
    }

    /**
     * Получить P&L по позициям (для столбчатой диаграммы).
     */
    public PnlResponse getPnl(Long userId) {
        List<PortfolioPosition> positions = positionRepository.findByUserId(userId);

        BigDecimal totalPnl = BigDecimal.ZERO;
        List<PnlResponse.PnlItem> items = new ArrayList<>();

        for (PortfolioPosition pos : positions) {
            // Получаем название инструмента из справочника
            String instrumentName = instrumentRepository.findByTicker(pos.getTicker())
                    .map(Instrument::getShortName)
                    .orElse(null);

            BigDecimal pnl = pos.getUnrealizedPnl() != null ? pos.getUnrealizedPnl() : BigDecimal.ZERO;
            totalPnl = totalPnl.add(pnl);

            items.add(PnlResponse.PnlItem.builder()
                    .ticker(pos.getTicker())
                    .instrumentName(instrumentName)
                    .unrealizedPnl(pos.getUnrealizedPnl())
                    .unrealizedPnlPercent(pos.getUnrealizedPnlPercent())
                    .currentValue(pos.getCurrentValue())
                    .totalInvested(pos.getTotalInvested())
                    .build());
        }

        return PnlResponse.builder()
                .items(items)
                .totalPnl(totalPnl)
                .build();
    }

    private PortfolioPositionResponse toResponse(PortfolioPosition position) {
        // Получаем название из справочника инструментов (если загружен)
        String instrumentName = instrumentRepository.findByTicker(position.getTicker())
                .map(Instrument::getShortName)
                .orElse(null);

        return PortfolioPositionResponse.builder()
                .ticker(position.getTicker())
                .instrumentName(instrumentName)
                .instrumentType(position.getInstrumentType())
                .totalQuantity(position.getTotalQuantity())
                .averagePrice(position.getAveragePrice())
                .totalInvested(position.getTotalInvested())
                .currentPrice(position.getCurrentPrice())
                .currentValue(position.getCurrentValue())
                .unrealizedPnl(position.getUnrealizedPnl())
                .unrealizedPnlPercent(position.getUnrealizedPnlPercent())
                .priceUpdatedAt(position.getPriceUpdatedAt())
                .recalculatedAt(position.getRecalculatedAt())
                .build();
    }
}
