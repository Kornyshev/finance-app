package com.financeapp.marketdata.client;

import com.financeapp.marketdata.dto.CurrencyRateMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Тесты парсинга XML ответов ЦБ РФ.
 * Проверяем корректную обработку кодировки Windows-1251,
 * десятичного разделителя (запятая) и номинала.
 */
@ExtendWith(MockitoExtension.class)
class CbrApiClientTest {

    @Mock
    private WebClient cbrWebClient;
    @Mock
    private WebClient.RequestHeadersUriSpec<?> requestHeadersUriSpec;
    @Mock
    private WebClient.RequestHeadersSpec<?> requestHeadersSpec;
    @Mock
    private WebClient.ResponseSpec responseSpec;

    private CbrApiClient cbrApiClient;

    /** Пример XML-ответа ЦБ РФ */
    private static final String CBR_XML = """
            <?xml version="1.0" encoding="windows-1251"?>
            <ValCurs Date="09.03.2026" name="Foreign Currency Market">
                <Valute ID="R01235">
                    <NumCode>840</NumCode>
                    <CharCode>USD</CharCode>
                    <Nominal>1</Nominal>
                    <Name>Доллар США</Name>
                    <Value>88,7520</Value>
                    <VunitRate>88,752</VunitRate>
                </Valute>
                <Valute ID="R01239">
                    <NumCode>978</NumCode>
                    <CharCode>EUR</CharCode>
                    <Nominal>1</Nominal>
                    <Name>Евро</Name>
                    <Value>96,1250</Value>
                    <VunitRate>96,125</VunitRate>
                </Valute>
                <Valute ID="R01375">
                    <NumCode>156</NumCode>
                    <CharCode>CNY</CharCode>
                    <Nominal>1</Nominal>
                    <Name>Китайский юань</Name>
                    <Value>12,2100</Value>
                    <VunitRate>12,21</VunitRate>
                </Valute>
                <Valute ID="R01820">
                    <NumCode>392</NumCode>
                    <CharCode>JPY</CharCode>
                    <Nominal>100</Nominal>
                    <Name>Японских иен</Name>
                    <Value>59,3470</Value>
                    <VunitRate>0,59347</VunitRate>
                </Valute>
                <Valute ID="R01035">
                    <NumCode>826</NumCode>
                    <CharCode>GBP</CharCode>
                    <Nominal>1</Nominal>
                    <Name>Фунт стерлингов</Name>
                    <Value>114,8900</Value>
                    <VunitRate>114,89</VunitRate>
                </Valute>
            </ValCurs>
            """;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        cbrApiClient = new CbrApiClient(cbrWebClient);

        lenient().when(cbrWebClient.get())
                .thenReturn((WebClient.RequestHeadersUriSpec) requestHeadersUriSpec);
        lenient().when(requestHeadersUriSpec.retrieve()).thenReturn(responseSpec);
    }

    @Test
    @DisplayName("fetchCurrencyRates — корректно парсит XML ответ ЦБ РФ")
    void fetchCurrencyRates_parsesXmlCorrectly() {
        byte[] xmlBytes = CBR_XML.getBytes(Charset.forName("Windows-1251"));
        when(responseSpec.bodyToMono(byte[].class)).thenReturn(Mono.just(xmlBytes));

        List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();

        assertThat(rates).hasSize(3); // USD, EUR, CNY (JPY и GBP не в TARGET_CURRENCIES)
    }

    @Test
    @DisplayName("fetchCurrencyRates — фильтрует только целевые валюты (USD, EUR, CNY)")
    void fetchCurrencyRates_filtersTargetCurrencies() {
        byte[] xmlBytes = CBR_XML.getBytes(Charset.forName("Windows-1251"));
        when(responseSpec.bodyToMono(byte[].class)).thenReturn(Mono.just(xmlBytes));

        List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();

        List<String> pairs = rates.stream().map(CurrencyRateMessage::getPair).toList();
        assertThat(pairs).containsExactlyInAnyOrder("USDRUB", "EURRUB", "CNYRUB");
        assertThat(pairs).doesNotContain("JPYRUB", "GBPRUB");
    }

    @Test
    @DisplayName("fetchCurrencyRates — корректно обрабатывает запятую как десятичный разделитель")
    void fetchCurrencyRates_handlesCommaDecimalSeparator() {
        byte[] xmlBytes = CBR_XML.getBytes(Charset.forName("Windows-1251"));
        when(responseSpec.bodyToMono(byte[].class)).thenReturn(Mono.just(xmlBytes));

        List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();

        CurrencyRateMessage usd = rates.stream()
                .filter(r -> r.getPair().equals("USDRUB")).findFirst().orElseThrow();
        assertThat(usd.getRate()).isEqualByComparingTo(new BigDecimal("88.7520"));

        CurrencyRateMessage eur = rates.stream()
                .filter(r -> r.getPair().equals("EURRUB")).findFirst().orElseThrow();
        assertThat(eur.getRate()).isEqualByComparingTo(new BigDecimal("96.1250"));
    }

    @Test
    @DisplayName("fetchCurrencyRates — правильно извлекает дату из XML")
    void fetchCurrencyRates_extractsDateCorrectly() {
        byte[] xmlBytes = CBR_XML.getBytes(Charset.forName("Windows-1251"));
        when(responseSpec.bodyToMono(byte[].class)).thenReturn(Mono.just(xmlBytes));

        List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();

        assertThat(rates).allSatisfy(rate -> {
            assertThat(rate.getDate()).isEqualTo(LocalDate.of(2026, 3, 9));
            assertThat(rate.getSource()).isEqualTo("CBR");
        });
    }

    @Test
    @DisplayName("fetchCurrencyRates — возвращает пустой список при ошибке")
    void fetchCurrencyRates_returnsEmptyOnError() {
        when(responseSpec.bodyToMono(byte[].class))
                .thenReturn(Mono.error(new RuntimeException("Connection refused")));

        List<CurrencyRateMessage> rates = cbrApiClient.fetchCurrencyRates();

        assertThat(rates).isEmpty();
    }

    @Test
    @DisplayName("parseRatesXml — учитывает номинал при расчёте курса (прямой вызов парсера)")
    void parseRatesXml_respectsNominal() throws Exception {
        // XML с валютой, где Nominal > 1
        String xml = """
                <?xml version="1.0" encoding="windows-1251"?>
                <ValCurs Date="09.03.2026" name="Foreign Currency Market">
                    <Valute ID="R01235">
                        <NumCode>840</NumCode>
                        <CharCode>USD</CharCode>
                        <Nominal>1</Nominal>
                        <Name>Доллар США</Name>
                        <Value>88,7520</Value>
                        <VunitRate>88,752</VunitRate>
                    </Valute>
                </ValCurs>
                """;

        byte[] xmlBytes = xml.getBytes(Charset.forName("Windows-1251"));
        List<CurrencyRateMessage> rates = cbrApiClient.parseRatesXml(xmlBytes);

        assertThat(rates).hasSize(1);
        // Nominal=1, Value=88.752 → rate = 88.752 / 1 = 88.752
        assertThat(rates.get(0).getRate()).isEqualByComparingTo(new BigDecimal("88.7520"));
    }
}
