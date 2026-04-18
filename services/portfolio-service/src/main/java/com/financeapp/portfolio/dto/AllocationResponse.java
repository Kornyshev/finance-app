package com.financeapp.portfolio.dto;

import com.financeapp.portfolio.entity.InstrumentType;
import lombok.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * DTO для распределения портфеля по типам инструментов (для круговой диаграммы).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AllocationResponse {

    private List<AllocationItem> items;
    private BigDecimal totalValue;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AllocationItem {
        private InstrumentType instrumentType;
        private BigDecimal value;
        private BigDecimal percent;
        private int positionCount;
    }
}
