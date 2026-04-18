package com.financeapp.portfolio.kafka;

import com.financeapp.portfolio.entity.CurrencyRate;
import com.financeapp.portfolio.entity.Instrument;
import com.financeapp.portfolio.entity.InstrumentType;
import com.financeapp.portfolio.entity.PortfolioPosition;
import com.financeapp.portfolio.repository.CurrencyRateRepository;
import com.financeapp.portfolio.repository.InstrumentRepository;
import com.financeapp.portfolio.repository.PortfolioPositionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для Kafka-консьюмера рыночных данных.
 * Проверяем: обновление цен, расчёт P&L, сохранение инструментов и курсов валют.
 */
@ExtendWith(MockitoExtension.class)
class MarketDataConsumerTest {

    @Mock
    private PortfolioPositionRepository positionRepository;

    @Mock
    private InstrumentRepository instrumentRepository;

    @Mock
    private CurrencyRateRepository currencyRateRepository;

    @InjectMocks
    private MarketDataConsumer consumer;

    @Test
    void handleQuote_updatesPositionPriceAndPnl() {
        // Позиция: 100 акций SBER, средняя цена 200, вложено 20 000
        PortfolioPosition position = PortfolioPosition.builder()
                .userId(1L)
                .ticker("SBER")
                .instrumentType(InstrumentType.STOCK)
                .totalQuantity(100)
                .averagePrice(new BigDecimal("200.000000"))
                .totalInvested(new BigDecimal("20000.00"))
                .build();

        when(positionRepository.findByTicker("SBER")).thenReturn(List.of(position));

        // Пришла котировка: SBER = 250
        QuoteMessage quote = QuoteMessage.builder()
                .ticker("SBER")
                .price(new BigDecimal("250.00"))
                .timestamp(LocalDateTime.now())
                .build();

        consumer.handleQuote(quote);

        // currentValue = 250 × 100 = 25 000
        assertThat(position.getCurrentPrice()).isEqualByComparingTo("250.00");
        assertThat(position.getCurrentValue()).isEqualByComparingTo("25000.00");
        // unrealizedPnl = 25 000 − 20 000 = 5 000
        assertThat(position.getUnrealizedPnl()).isEqualByComparingTo("5000.00");
        // unrealizedPnlPercent = (5000 / 20000) × 100 = 25.0000
        assertThat(position.getUnrealizedPnlPercent()).isEqualByComparingTo("25.0000");
        assertThat(position.getPriceUpdatedAt()).isNotNull();

        verify(positionRepository).save(position);
    }

    @Test
    void handleQuote_multiplePositions_updatesAll() {
        // Два пользователя с SBER
        PortfolioPosition pos1 = PortfolioPosition.builder()
                .userId(1L).ticker("SBER").instrumentType(InstrumentType.STOCK)
                .totalQuantity(10).averagePrice(new BigDecimal("200"))
                .totalInvested(new BigDecimal("2000.00")).build();
        PortfolioPosition pos2 = PortfolioPosition.builder()
                .userId(2L).ticker("SBER").instrumentType(InstrumentType.STOCK)
                .totalQuantity(50).averagePrice(new BigDecimal("180"))
                .totalInvested(new BigDecimal("9000.00")).build();

        when(positionRepository.findByTicker("SBER")).thenReturn(List.of(pos1, pos2));

        consumer.handleQuote(QuoteMessage.builder().ticker("SBER").price(new BigDecimal("220")).build());

        verify(positionRepository, times(2)).save(any());
        assertThat(pos1.getCurrentValue()).isEqualByComparingTo("2200.00");
        assertThat(pos2.getCurrentValue()).isEqualByComparingTo("11000.00");
    }

    @Test
    void handleQuote_noPositions_doesNothing() {
        when(positionRepository.findByTicker("GAZP")).thenReturn(List.of());

        consumer.handleQuote(QuoteMessage.builder().ticker("GAZP").price(new BigDecimal("150")).build());

        verify(positionRepository, never()).save(any());
    }

    @Test
    void handleQuote_nullMessage_doesNothing() {
        consumer.handleQuote(null);
        verify(positionRepository, never()).findByTicker(any());
    }

    @Test
    void handleQuote_nullPrice_doesNothing() {
        consumer.handleQuote(QuoteMessage.builder().ticker("SBER").price(null).build());
        verify(positionRepository, never()).findByTicker(any());
    }

    @Test
    void handleInstrument_createsNewInstrument() {
        when(instrumentRepository.findByTicker("SBER")).thenReturn(Optional.empty());

        InstrumentMessage msg = InstrumentMessage.builder()
                .ticker("SBER")
                .shortName("Сбербанк")
                .fullName("ПАО Сбербанк")
                .type("common_share")
                .board("TQBR")
                .currency("RUB")
                .lotSize(10)
                .build();

        consumer.handleInstrument(msg);

        ArgumentCaptor<Instrument> captor = ArgumentCaptor.forClass(Instrument.class);
        verify(instrumentRepository).save(captor.capture());
        Instrument saved = captor.getValue();
        assertThat(saved.getTicker()).isEqualTo("SBER");
        assertThat(saved.getShortName()).isEqualTo("Сбербанк");
        assertThat(saved.getCurrency()).isEqualTo("RUB");
    }

    @Test
    void handleInstrument_updatesExisting() {
        Instrument existing = Instrument.builder().ticker("SBER").shortName("Old Name").build();
        when(instrumentRepository.findByTicker("SBER")).thenReturn(Optional.of(existing));

        consumer.handleInstrument(InstrumentMessage.builder()
                .ticker("SBER").shortName("Сбербанк").type("common_share").build());

        verify(instrumentRepository).save(existing);
        assertThat(existing.getShortName()).isEqualTo("Сбербанк");
    }

    @Test
    void handleInstrument_nullMessage_doesNothing() {
        consumer.handleInstrument(null);
        verify(instrumentRepository, never()).save(any());
    }

    @Test
    void handleCurrencyRate_createsNewRate() {
        when(currencyRateRepository.findByPair("USDRUB")).thenReturn(Optional.empty());

        CurrencyRateMessage msg = CurrencyRateMessage.builder()
                .pair("USDRUB")
                .rate(new BigDecimal("92.50"))
                .date(LocalDate.of(2026, 4, 13))
                .source("CBR")
                .build();

        consumer.handleCurrencyRate(msg);

        ArgumentCaptor<CurrencyRate> captor = ArgumentCaptor.forClass(CurrencyRate.class);
        verify(currencyRateRepository).save(captor.capture());
        assertThat(captor.getValue().getPair()).isEqualTo("USDRUB");
        assertThat(captor.getValue().getRate()).isEqualByComparingTo("92.50");
    }

    @Test
    void handleCurrencyRate_updatesExisting() {
        CurrencyRate existing = CurrencyRate.builder().pair("USDRUB").rate(new BigDecimal("90")).build();
        when(currencyRateRepository.findByPair("USDRUB")).thenReturn(Optional.of(existing));

        consumer.handleCurrencyRate(CurrencyRateMessage.builder()
                .pair("USDRUB").rate(new BigDecimal("93.00")).date(LocalDate.now()).source("CBR").build());

        verify(currencyRateRepository).save(existing);
        assertThat(existing.getRate()).isEqualByComparingTo("93.00");
    }

    @Test
    void handleCurrencyRate_nullMessage_doesNothing() {
        consumer.handleCurrencyRate(null);
        verify(currencyRateRepository, never()).save(any());
    }
}
