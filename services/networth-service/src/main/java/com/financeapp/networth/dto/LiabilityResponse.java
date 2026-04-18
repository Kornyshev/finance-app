package com.financeapp.networth.dto;

import com.financeapp.networth.entity.LiabilityCategory;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DTO ответа для обязательства.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LiabilityResponse {

    private Long id;
    private String name;
    private LiabilityCategory category;
    private BigDecimal value;
    private String currency;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
