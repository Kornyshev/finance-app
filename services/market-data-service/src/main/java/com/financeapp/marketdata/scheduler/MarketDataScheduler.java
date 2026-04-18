package com.financeapp.marketdata.scheduler;

import com.financeapp.marketdata.client.CbrApiClient;
import com.financeapp.marketdata.client.MoexApiClient;
import com.financeapp.marketdata.config.MarketDataProperties;
import com.financeapp.marketdata.dto.CurrencyRateMessage;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import com.financeapp.marketdata.kafka.MarketDataProducer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Планировщик периодического сбора рыночных данных.
 * Cron-выражения настраиваются в application.yml.
 * Каждый метод ловит все исключения, чтобы ошибка в одном не влияла на другие.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketDataScheduler {

    private final MoexApiClient moexApiClient;
    private final CbrApiClient cbrApiClient;
    private final MarketDataProducer producer;
    private final MarketDataProperties properties;

    /** Время последнего успешного обновления котировок */
    @Getter
    private final AtomicReference<LocalDateTime> lastQuotesUpdate = new AtomicReference<>();

    /** Время последнего успешного обновления инструментов */
    @Getter
    private final AtomicReference<LocalDateTime> lastInstrumentsUpdate = new AtomicReference<>();

    /** Время последнего успешного обновления курсов валют */
    @Getter
    private final AtomicReference<LocalDateTime> lastCurrenciesUpdate = new AtomicReference<>();

    /** Обновление котировок акций — каждые 30 минут в рабочие дни */
    @Scheduled(cron = "${market-data.schedule.quotes-cron}")
    public void updateQuotes() {
        log.info("Начало обновления котировок...");
        try {
            List<QuoteMessage> quotes = moexApiClient.fetchQuotes(properties.getTickers());
            quotes.forEach(producer::sendQuote);
            lastQuotesUpdate.set(LocalDateTime.now());
            log.info("Обновлено {} котировок", quotes.size());
        } catch (Exception e) {
            log.error("Ошибка при обновлении котировок", e);
        }
    }

    /** Обновление справочника инструментов — раз в сутки */
    @Scheduled(cron = "${market-data.schedule.instruments-cron}")
    public void updateInstruments() {
        log.info("Начало обновления справочника инструментов...");
        try {
            List<InstrumentMessage> instruments = moexApiClient.fetchInstruments();
            instruments.forEach(producer::sendInstrument);
            lastInstrumentsUpdate.set(LocalDateTime.now());
            log.info("Обновлено {} инструментов", instruments.size());
        } catch (Exception e) {
            log.error("Ошибка при обновлении инструментов", e);
        }
    }

    /** Обновление курсов валют ЦБ — раз в сутки */
    @Scheduled(cron = "${market-data.schedule.currencies-cron}")
    public void updateCurrencies() {
        log.info("Начало обновления курсов валют...");
        try {
            List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();
            rates.forEach(producer::sendCurrencyRate);
            lastCurrenciesUpdate.set(LocalDateTime.now());
            log.info("Обновлено {} курсов валют", rates.size());
        } catch (Exception e) {
            log.error("Ошибка при обновлении курсов валют", e);
        }
    }
}
