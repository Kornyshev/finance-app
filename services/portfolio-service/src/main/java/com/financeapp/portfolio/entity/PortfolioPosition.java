package com.financeapp.portfolio.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Кэшированная позиция портфеля.
 * Пересчитывается из всех сделок пользователя по данному тикеру.
 * Пара (user_id, ticker) уникальна.
 */
@Entity
@Table(name = "portfolio_positions",
        uniqueConstraints = @UniqueConstraint(name = "uq_positions_user_ticker",
                columnNames = {"user_id", "ticker"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioPosition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 20)
    private String ticker;

    @Enumerated(EnumType.STRING)
    @Column(name = "instrument_type", nullable = false, length = 20)
    private InstrumentType instrumentType;

    @Column(name = "total_quantity", nullable = false)
    private Integer totalQuantity;

    @Column(name = "average_price", nullable = false, precision = 18, scale = 6)
    private BigDecimal averagePrice;

    @Column(name = "total_invested", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalInvested;

    @Column(name = "current_price", precision = 18, scale = 6)
    private BigDecimal currentPrice;

    @Column(name = "current_value", precision = 18, scale = 2)
    private BigDecimal currentValue;

    @Column(name = "unrealized_pnl", precision = 18, scale = 2)
    private BigDecimal unrealizedPnl;

    @Column(name = "unrealized_pnl_percent", precision = 10, scale = 4)
    private BigDecimal unrealizedPnlPercent;

    @Column(name = "price_updated_at")
    private LocalDateTime priceUpdatedAt;

    @Column(name = "recalculated_at")
    private LocalDateTime recalculatedAt;
}
