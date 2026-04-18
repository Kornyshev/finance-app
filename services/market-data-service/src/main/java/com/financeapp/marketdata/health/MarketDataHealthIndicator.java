package com.financeapp.marketdata.health;

import com.financeapp.marketdata.scheduler.MarketDataScheduler;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Кастомный индикатор здоровья для market-data-service.
 * Показывает время последнего успешного обновления данных.
 * Статус DOWN — если котировки не обновлялись более 2 часов.
 */
@Component
@RequiredArgsConstructor
public class MarketDataHealthIndicator implements HealthIndicator {

    private final MarketDataScheduler scheduler;

    private static final Duration MAX_QUOTES_AGE = Duration.ofHours(2);

    @Override
    public Health health() {
        Health.Builder builder = Health.up();

        LocalDateTime lastQuotes = scheduler.getLastQuotesUpdate().get();
        LocalDateTime lastInstruments = scheduler.getLastInstrumentsUpdate().get();
        LocalDateTime lastCurrencies = scheduler.getLastCurrenciesUpdate().get();

        builder.withDetail("lastQuotesUpdate",
                lastQuotes != null ? lastQuotes.toString() : "never");
        builder.withDetail("lastInstrumentsUpdate",
                lastInstruments != null ? lastInstruments.toString() : "never");
        builder.withDetail("lastCurrenciesUpdate",
                lastCurrencies != null ? lastCurrencies.toString() : "never");

        // Сервис только запустился — котировки ещё не загружались
        if (lastQuotes == null) {
            return builder.status("UNKNOWN")
                    .withDetail("reason", "Котировки ещё не загружались")
                    .build();
        }

        // Котировки устарели
        if (Duration.between(lastQuotes, LocalDateTime.now()).compareTo(MAX_QUOTES_AGE) > 0) {
            return builder.down()
                    .withDetail("reason",
                            "Котировки не обновлялись более " + MAX_QUOTES_AGE.toHours() + " часов")
                    .build();
        }

        return builder.build();
    }
}
