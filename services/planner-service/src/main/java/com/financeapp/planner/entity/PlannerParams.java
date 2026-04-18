package com.financeapp.planner.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Сущность параметров планировщика.
 * Один набор параметров на пользователя (userId — уникален).
 */
@Entity
@Table(name = "planner_params")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlannerParams {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "initial_capital", nullable = false, precision = 18, scale = 2)
    private BigDecimal initialCapital;

    @Column(name = "monthly_savings", nullable = false, precision = 18, scale = 2)
    private BigDecimal monthlySavings;

    @Column(name = "expected_return", nullable = false, precision = 8, scale = 4)
    private BigDecimal expectedReturn;

    @Column(name = "horizon_years", nullable = false)
    private Integer horizonYears;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
