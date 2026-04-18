package com.financeapp.planner.dto;

import lombok.*;

import java.math.BigDecimal;

/**
 * Данные за один год прогноза.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class YearlyDataPoint {

    private int year;
    private BigDecimal capitalStart;
    private BigDecimal contributions;
    private BigDecimal investmentReturn;
    private BigDecimal capitalEnd;
}
