package com.financeapp.marketdata.scheduler;

import com.financeapp.marketdata.client.CbrApiClient;
import com.financeapp.marketdata.client.MoexApiClient;
import com.financeapp.marketdata.config.MarketDataProperties;
import com.financeapp.marketdata.dto.CurrencyRateMessage;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import com.financeapp.marketdata.kafka.MarketDataProducer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Тесты планировщика.
 * Проверяем, что данные из клиентов корректно передаются в Kafka-продюсер,
 * и что timestamps обновляются при успешном выполнении.
 */
@ExtendWith(MockitoExtension.class)
class MarketDataSchedulerTest {

    @Mock
    private MoexApiClient moexApiClient;
    @Mock
    private CbrApiClient cbrApiClient;
    @Mock
    private MarketDataProducer producer;
    @Mock
    private MarketDataProperties properties;

    private MarketDataScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new MarketDataScheduler(moexApiClient, cbrApiClient, producer, properties);
    }

    @Test
    @DisplayName("updateQuotes — получает котировки и отправляет в Kafka, обновляет timestamp")
    void updateQuotes_fetchesAndPublishes() {
        List<String> tickers = List.of("SBER", "GAZP");
        when(properties.getTickers()).thenReturn(tickers);

        QuoteMessage quote1 = QuoteMessage.builder()
                .ticker("SBER").price(BigDecimal.valueOf(285.50))
                .timestamp(LocalDateTime.now()).build();
        QuoteMessage quote2 = QuoteMessage.builder()
                .ticker("GAZP").price(BigDecimal.valueOf(152.40))
                .timestamp(LocalDateTime.now()).build();

        when(moexApiClient.fetchQuotes(tickers)).thenReturn(List.of(quote1, quote2));

        assertThat(scheduler.getLastQuotesUpdate().get()).isNull();

        scheduler.updateQuotes();

        verify(producer).sendQuote(quote1);
        verify(producer).sendQuote(quote2);
        assertThat(scheduler.getLastQuotesUpdate().get()).isNotNull();
    }

    @Test
    @DisplayName("updateInstruments — получает инструменты и отправляет в Kafka")
    void updateInstruments_fetchesAndPublishes() {
        InstrumentMessage instrument = InstrumentMessage.builder()
                .ticker("SBER").shortName("Сбербанк").type("STOCK").build();

        when(moexApiClient.fetchInstruments()).thenReturn(List.of(instrument));

        scheduler.updateInstruments();

        verify(producer).sendInstrument(instrument);
        assertThat(scheduler.getLastInstrumentsUpdate().get()).isNotNull();
    }

    @Test
    @DisplayName("updateCurrencies — получает курсы валют и отправляет в Kafka")
    void updateCurrencies_fetchesAndPublishes() {
        CurrencyRateMessage rate = CurrencyRateMessage.builder()
                .pair("USDRUB").rate(BigDecimal.valueOf(88.75))
                .date(LocalDate.now()).source("CBR").build();

        when(cbrApiClient.fetchCurrencyRates()).thenReturn(List.of(rate));

        scheduler.updateCurrencies();

        verify(producer).sendCurrencyRate(rate);
        assertThat(scheduler.getLastCurrenciesUpdate().get()).isNotNull();
    }

    @Test
    @DisplayName("updateQuotes — при ошибке клиента не падает и не обновляет timestamp")
    void updateQuotes_onError_doesNotUpdateTimestamp() {
        when(properties.getTickers()).thenReturn(List.of("SBER"));
        when(moexApiClient.fetchQuotes(anyList()))
                .thenThrow(new RuntimeException("API unavailable"));

        scheduler.updateQuotes();

        verify(producer, never()).sendQuote(any());
        assertThat(scheduler.getLastQuotesUpdate().get()).isNull();
    }
}
