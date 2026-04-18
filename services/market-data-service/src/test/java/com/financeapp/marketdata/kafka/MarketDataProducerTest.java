package com.financeapp.marketdata.kafka;

import com.financeapp.marketdata.config.MarketDataProperties;
import com.financeapp.marketdata.dto.CurrencyRateMessage;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Тесты Kafka-продюсера.
 * Проверяем отправку в правильный топик с правильным ключом.
 */
@ExtendWith(MockitoExtension.class)
class MarketDataProducerTest {

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private MarketDataProperties properties;

    @Mock
    private MarketDataProperties.Topics topics;

    private MarketDataProducer producer;

    @BeforeEach
    void setUp() {
        producer = new MarketDataProducer(kafkaTemplate, properties);
        when(properties.getTopics()).thenReturn(topics);
    }

    @Test
    @DisplayName("sendQuote — отправляет котировку в топик market-data.quotes с тикером в качестве ключа")
    void sendQuote_sendsToCorrectTopicWithTickerAsKey() {
        when(topics.getQuotes()).thenReturn("market-data.quotes");

        QuoteMessage quote = QuoteMessage.builder()
                .ticker("SBER")
                .board("TQBR")
                .price(BigDecimal.valueOf(285.50))
                .timestamp(LocalDateTime.now())
                .build();

        producer.sendQuote(quote);

        verify(kafkaTemplate).send("market-data.quotes", "SBER", quote);
    }

    @Test
    @DisplayName("sendInstrument — отправляет инструмент в топик market-data.instruments с тикером в качестве ключа")
    void sendInstrument_sendsToCorrectTopicWithTickerAsKey() {
        when(topics.getInstruments()).thenReturn("market-data.instruments");

        InstrumentMessage instrument = InstrumentMessage.builder()
                .ticker("GAZP")
                .shortName("ГАЗПРОМ ао")
                .type("STOCK")
                .board("TQBR")
                .build();

        producer.sendInstrument(instrument);

        verify(kafkaTemplate).send("market-data.instruments", "GAZP", instrument);
    }

    @Test
    @DisplayName("sendCurrencyRate — отправляет курс валюты в топик market-data.currencies с парой в качестве ключа")
    void sendCurrencyRate_sendsToCorrectTopicWithPairAsKey() {
        when(topics.getCurrencies()).thenReturn("market-data.currencies");

        CurrencyRateMessage rate = CurrencyRateMessage.builder()
                .pair("USDRUB")
                .rate(BigDecimal.valueOf(88.75))
                .date(LocalDate.now())
                .source("CBR")
                .build();

        producer.sendCurrencyRate(rate);

        verify(kafkaTemplate).send("market-data.currencies", "USDRUB", rate);
    }
}
