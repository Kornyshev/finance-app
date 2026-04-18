package com.financeapp.portfolio.repository;

import com.financeapp.portfolio.entity.Trade;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Репозиторий сделок.
 * Все запросы фильтруются по userId — пользователь видит только свои сделки.
 */
public interface TradeRepository extends JpaRepository<Trade, Long> {

    Page<Trade> findByUserId(Long userId, Pageable pageable);

    Optional<Trade> findByUserIdAndId(Long userId, Long id);

    List<Trade> findByUserIdAndTicker(Long userId, String ticker);

    /**
     * Проверка дубликата сделки при CSV-импорте.
     * Сделка считается дубликатом, если совпадают: пользователь, тикер, дата, количество и цена.
     */
    boolean existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
            Long userId, String ticker, LocalDate tradeDate, Integer quantity, BigDecimal price);
}
