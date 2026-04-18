package com.financeapp.marketdata.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Тесты парсинга ответов MOEX ISS API.
 * Используем моки WebClient — без реальных HTTP-запросов.
 */
@ExtendWith(MockitoExtension.class)
class MoexApiClientTest {

    @Mock
    private WebClient moexWebClient;
    @Mock
    private WebClient.RequestHeadersUriSpec<?> requestHeadersUriSpec;
    @Mock
    private WebClient.RequestHeadersSpec<?> requestHeadersSpec;
    @Mock
    private WebClient.ResponseSpec responseSpec;

    private MoexApiClient moexApiClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        moexApiClient = new MoexApiClient(moexWebClient);

        // Настраиваем цепочку WebClient mock-ов
        lenient().when(moexWebClient.get())
                .thenReturn((WebClient.RequestHeadersUriSpec) requestHeadersUriSpec);
        lenient().when(requestHeadersUriSpec.uri(anyString()))
                .thenReturn((WebClient.RequestHeadersSpec) requestHeadersSpec);
        lenient().when(requestHeadersSpec.retrieve()).thenReturn(responseSpec);
    }

    @Test
    @DisplayName("fetchQuotes — корректно парсит JSON-ответ MOEX ISS с блоками securities и marketdata")
    void fetchQuotes_parsesResponseCorrectly() throws Exception {
        String json = """
                {
                  "securities": {
                    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
                    "data": [
                      ["SBER", "Сбербанк", 283.20],
                      ["GAZP", "ГАЗПРОМ ао", 150.10]
                    ]
                  },
                  "marketdata": {
                    "columns": ["SECID", "LAST", "VOLTODAY", "CHANGE", "CHANGEPCT", "UPDATETIME"],
                    "data": [
                      ["SBER", 285.50, 15234500, 2.30, 0.81, "15:30:00"],
                      ["GAZP", 152.40, 8765400, 2.30, 1.53, "15:30:00"]
                    ]
                  }
                }
                """;

        JsonNode jsonNode = objectMapper.readTree(json);
        when(responseSpec.bodyToMono(JsonNode.class)).thenReturn(Mono.just(jsonNode));

        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(List.of("SBER", "GAZP"));

        assertThat(quotes).hasSize(2);

        QuoteMessage sber = quotes.stream()
                .filter(q -> q.getTicker().equals("SBER")).findFirst().orElseThrow();
        assertThat(sber.getBoard()).isEqualTo("TQBR");
        assertThat(sber.getPrice()).isEqualByComparingTo(new BigDecimal("285.5"));
        assertThat(sber.getPreviousClose()).isEqualByComparingTo(new BigDecimal("283.2"));
        assertThat(sber.getChange()).isEqualByComparingTo(new BigDecimal("2.3"));
        assertThat(sber.getChangePercent()).isEqualByComparingTo(new BigDecimal("0.81"));
        assertThat(sber.getVolume()).isEqualTo(15234500L);
        assertThat(sber.getTimestamp()).isNotNull();
    }

    @Test
    @DisplayName("fetchQuotes — фильтрует по запрошенным тикерам")
    void fetchQuotes_filtersByTickers() throws Exception {
        String json = """
                {
                  "securities": {
                    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
                    "data": [
                      ["SBER", "Сбербанк", 283.20],
                      ["GAZP", "ГАЗПРОМ ао", 150.10],
                      ["LKOH", "ЛУКОЙЛ", 7000.00]
                    ]
                  },
                  "marketdata": {
                    "columns": ["SECID", "LAST", "VOLTODAY", "CHANGE", "CHANGEPCT", "UPDATETIME"],
                    "data": [
                      ["SBER", 285.50, 15234500, 2.30, 0.81, "15:30:00"],
                      ["GAZP", 152.40, 8765400, 2.30, 1.53, "15:30:00"],
                      ["LKOH", 7050.00, 1234000, 50.00, 0.71, "15:30:00"]
                    ]
                  }
                }
                """;

        JsonNode jsonNode = objectMapper.readTree(json);
        when(responseSpec.bodyToMono(JsonNode.class)).thenReturn(Mono.just(jsonNode));

        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(List.of("SBER"));

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).getTicker()).isEqualTo("SBER");
    }

    @Test
    @DisplayName("fetchQuotes — возвращает пустой список при ошибке API")
    void fetchQuotes_returnsEmptyOnError() {
        when(responseSpec.bodyToMono(JsonNode.class))
                .thenReturn(Mono.error(new RuntimeException("Connection refused")));

        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(List.of("SBER"));

        assertThat(quotes).isEmpty();
    }

    @Test
    @DisplayName("fetchQuotes — обрабатывает null-значения в данных MOEX")
    void fetchQuotes_handlesNullValues() throws Exception {
        String json = """
                {
                  "securities": {
                    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
                    "data": [
                      ["SBER", "Сбербанк", null]
                    ]
                  },
                  "marketdata": {
                    "columns": ["SECID", "LAST", "VOLTODAY", "CHANGE", "CHANGEPCT", "UPDATETIME"],
                    "data": [
                      ["SBER", 285.50, null, null, null, null]
                    ]
                  }
                }
                """;

        JsonNode jsonNode = objectMapper.readTree(json);
        when(responseSpec.bodyToMono(JsonNode.class)).thenReturn(Mono.just(jsonNode));

        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(List.of("SBER"));

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).getPrice()).isEqualByComparingTo(new BigDecimal("285.5"));
        assertThat(quotes.get(0).getPreviousClose()).isNull();
        assertThat(quotes.get(0).getVolume()).isNull();
    }

    @Test
    @DisplayName("fetchQuotes — пропускает инструменты без цены (LAST = null)")
    void fetchQuotes_skipsInstrumentsWithoutPrice() throws Exception {
        String json = """
                {
                  "securities": {
                    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
                    "data": [
                      ["SBER", "Сбербанк", 283.20],
                      ["DEAD", "Неактивный", 0.00]
                    ]
                  },
                  "marketdata": {
                    "columns": ["SECID", "LAST", "VOLTODAY", "CHANGE", "CHANGEPCT", "UPDATETIME"],
                    "data": [
                      ["SBER", 285.50, 15234500, 2.30, 0.81, "15:30:00"],
                      ["DEAD", null, 0, null, null, null]
                    ]
                  }
                }
                """;

        JsonNode jsonNode = objectMapper.readTree(json);
        when(responseSpec.bodyToMono(JsonNode.class)).thenReturn(Mono.just(jsonNode));

        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(List.of());

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).getTicker()).isEqualTo("SBER");
    }

    @Test
    @DisplayName("parseBlock — корректно разбирает блок MOEX с columns и data")
    void parseBlock_parsesCorrectly() throws Exception {
        String json = """
                {
                  "testBlock": {
                    "columns": ["COL1", "COL2", "COL3"],
                    "data": [
                      ["val1", 42, 3.14],
                      ["val2", null, 100]
                    ]
                  }
                }
                """;

        JsonNode root = objectMapper.readTree(json);
        List<Map<String, Object>> result = moexApiClient.parseBlock(root, "testBlock");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).get("COL1")).isEqualTo("val1");
        assertThat(result.get(0).get("COL2")).isEqualTo(42L);
        assertThat(result.get(0).get("COL3")).isEqualTo(3.14);
        assertThat(result.get(1).get("COL2")).isNull();
    }

    @Test
    @DisplayName("parseBlock — возвращает пустой список для несуществующего блока")
    void parseBlock_returnsEmptyForMissingBlock() throws Exception {
        JsonNode root = objectMapper.readTree("{\"other\": {}}");

        List<Map<String, Object>> result = moexApiClient.parseBlock(root, "missing");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("fetchInstruments — корректно маппит поля MOEX в InstrumentMessage")
    void fetchInstruments_mapsFieldsCorrectly() throws Exception {
        String json = """
                {
                  "securities": {
                    "columns": ["SECID", "SHORTNAME", "SECNAME", "LOTSIZE", "FACEVALUE"],
                    "data": [
                      ["SBER", "Сбербанк", "Сбербанк России ПАО ао", 10, null],
                      ["GAZP", "ГАЗПРОМ ао", "Газпром ПАО ао", 10, null]
                    ]
                  }
                }
                """;

        JsonNode jsonNode = objectMapper.readTree(json);
        when(responseSpec.bodyToMono(JsonNode.class)).thenReturn(Mono.just(jsonNode));

        List<InstrumentMessage> instruments = moexApiClient.fetchInstruments();

        assertThat(instruments).hasSize(2);

        InstrumentMessage sber = instruments.get(0);
        assertThat(sber.getTicker()).isEqualTo("SBER");
        assertThat(sber.getShortName()).isEqualTo("Сбербанк");
        assertThat(sber.getFullName()).isEqualTo("Сбербанк России ПАО ао");
        assertThat(sber.getType()).isEqualTo("STOCK");
        assertThat(sber.getBoard()).isEqualTo("TQBR");
        assertThat(sber.getCurrency()).isEqualTo("RUB");
        assertThat(sber.getLotSize()).isEqualTo(10);
        assertThat(sber.getFaceValue()).isNull();
    }
}
