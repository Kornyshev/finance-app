package com.financeapp.marketdata.kafka;

import com.financeapp.marketdata.config.MarketDataProperties;
import com.financeapp.marketdata.dto.CurrencyRateMessage;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Kafka-продюсер для публикации рыночных данных.
 * Ключ сообщения — тикер или валютная пара.
 * Compact-топики хранят последнее значение по ключу.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketDataProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final MarketDataProperties properties;

    /** Отправить котировку в топик market-data.quotes */
    public void sendQuote(QuoteMessage quote) {
        kafkaTemplate.send(properties.getTopics().getQuotes(), quote.getTicker(), quote);
        log.debug("Отправлена котировка: {} = {}", quote.getTicker(), quote.getPrice());
    }

    /** Отправить метаданные инструмента в топик market-data.instruments */
    public void sendInstrument(InstrumentMessage instrument) {
        kafkaTemplate.send(properties.getTopics().getInstruments(),
                instrument.getTicker(), instrument);
        log.debug("Отправлен инструмент: {}", instrument.getTicker());
    }

    /** Отправить курс валюты в топик market-data.currencies */
    public void sendCurrencyRate(CurrencyRateMessage rate) {
        kafkaTemplate.send(properties.getTopics().getCurrencies(), rate.getPair(), rate);
        log.debug("Отправлен курс: {} = {}", rate.getPair(), rate.getRate());
    }
}
