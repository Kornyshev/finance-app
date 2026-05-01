package com.financeapp.portfolio.kafka;

import com.financeapp.portfolio.entity.CurrencyRate;
import com.financeapp.portfolio.entity.Instrument;
import com.financeapp.portfolio.entity.PortfolioPosition;
import com.financeapp.portfolio.repository.CurrencyRateRepository;
import com.financeapp.portfolio.repository.InstrumentRepository;
import com.financeapp.portfolio.repository.PortfolioPositionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Kafka-консьюмер для рыночных данных.
 * Слушает три топика: котировки, инструменты, курсы валют.
 * При получении котировки — обновляет currentPrice и пересчитывает P&L для всех пользователей,
 * у которых есть позиция по данному тикеру.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketDataConsumer {

    private final PortfolioPositionRepository positionRepository;
    private final InstrumentRepository instrumentRepository;
    private final CurrencyRateRepository currencyRateRepository;

    /**
     * Обработка котировок: обновить currentPrice и пересчитать P&L для всех позиций по тикеру.
     */
    // Используем выделенную фабрику quotesListenerContainerFactory, которая
    // игнорирует __TypeId__ из заголовков и десериализует тело сразу
    // в локальный portfolio.kafka.QuoteMessage. Так мы не зависим от FQN
    // продьюсерского класса (находится в чужом сервисе market-data-service).
    @KafkaListener(topics = "market-data.quotes", groupId = "portfolio-service",
            containerFactory = "quotesListenerContainerFactory")
    @Transactional
    public void handleQuote(QuoteMessage quote) {
        if (quote == null || quote.getTicker() == null || quote.getPrice() == null) {
            log.warn("Получено невалидное сообщение котировки: {}", quote);
            return;
        }

        String ticker = quote.getTicker();
        BigDecimal price = quote.getPrice();
        log.debug("Получена котировка: {} = {}", ticker, price);

        // Обновляем цену для всех пользователей с этим тикером
        List<PortfolioPosition> positions = positionRepository.findByTicker(ticker);
        for (PortfolioPosition position : positions) {
            position.setCurrentPrice(price);
            position.setPriceUpdatedAt(LocalDateTime.now());

            // Пересчёт currentValue и P&L
            BigDecimal currentValue = price.multiply(BigDecimal.valueOf(position.getTotalQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            position.setCurrentValue(currentValue);

            BigDecimal pnl = currentValue.subtract(position.getTotalInvested());
            position.setUnrealizedPnl(pnl);

            if (position.getTotalInvested().compareTo(BigDecimal.ZERO) != 0) {
                BigDecimal pnlPercent = pnl.divide(position.getTotalInvested(), 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100));
                position.setUnrealizedPnlPercent(pnlPercent);
            }

            positionRepository.save(position);
        }

        if (!positions.isEmpty()) {
            log.info("Обновлена цена {} = {} для {} позиций", ticker, price, positions.size());
        }
    }

    /**
     * Обработка метаданных инструментов: сохранить/обновить справочник.
     */
    @KafkaListener(topics = "market-data.instruments", groupId = "portfolio-service",
            containerFactory = "kafkaListenerContainerFactory")
    @Transactional
    public void handleInstrument(InstrumentMessage msg) {
        if (msg == null || msg.getTicker() == null) {
            log.warn("Получено невалидное сообщение инструмента: {}", msg);
            return;
        }

        Instrument instrument = instrumentRepository.findByTicker(msg.getTicker())
                .orElse(Instrument.builder().ticker(msg.getTicker()).build());

        instrument.setShortName(msg.getShortName());
        instrument.setFullName(msg.getFullName());
        instrument.setInstrumentType(msg.getType());
        instrument.setBoard(msg.getBoard());
        instrument.setCurrency(msg.getCurrency());
        instrument.setLotSize(msg.getLotSize());
        instrument.setFaceValue(msg.getFaceValue());

        instrumentRepository.save(instrument);
        log.debug("Обновлён инструмент: {} ({})", msg.getTicker(), msg.getShortName());
    }

    /**
     * Обработка курсов валют: сохранить/обновить курс.
     */
    @KafkaListener(topics = "market-data.currencies", groupId = "portfolio-service",
            containerFactory = "kafkaListenerContainerFactory")
    @Transactional
    public void handleCurrencyRate(CurrencyRateMessage msg) {
        if (msg == null || msg.getPair() == null || msg.getRate() == null) {
            log.warn("Получено невалидное сообщение курса валюты: {}", msg);
            return;
        }

        CurrencyRate rate = currencyRateRepository.findByPair(msg.getPair())
                .orElse(CurrencyRate.builder().pair(msg.getPair()).build());

        rate.setRate(msg.getRate());
        rate.setRateDate(msg.getDate());
        rate.setSource(msg.getSource());
        rate.setUpdatedAt(LocalDateTime.now());

        currencyRateRepository.save(rate);
        log.debug("Обновлён курс: {} = {}", msg.getPair(), msg.getRate());
    }
}
