package com.financeapp.marketdata.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.financeapp.marketdata.dto.InstrumentMessage;
import com.financeapp.marketdata.dto.QuoteMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Клиент для MOEX ISS API.
 * API бесплатный, без аутентификации, данные с задержкой 15 минут.
 * Формат ответа: блоки с массивами columns и data.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MoexApiClient {

    private final WebClient moexWebClient;

    /**
     * Получить котировки акций с доски TQBR.
     *
     * @param tickers список тикеров для фильтрации (пустой = все)
     * @return список котировок
     */
    public List<QuoteMessage> fetchQuotes(List<String> tickers) {
        return fetchBoardQuotes(tickers, "shares", "TQBR");
    }

    /**
     * Получить котировки облигаций с доски TQOB.
     *
     * @param tickers список тикеров для фильтрации (пустой = все)
     * @return список котировок
     */
    public List<QuoteMessage> fetchBondQuotes(List<String> tickers) {
        return fetchBoardQuotes(tickers, "bonds", "TQOB");
    }

    /**
     * Получить справочник всех инструментов с доски TQBR.
     *
     * @return список метаданных инструментов
     */
    public List<InstrumentMessage> fetchInstruments() {
        try {
            String uri = "/engines/stock/markets/shares/boards/TQBR/securities.json"
                    + "?iss.meta=off&iss.only=securities"
                    + "&securities.columns=SECID,SHORTNAME,SECNAME,LOTSIZE,FACEVALUE";

            JsonNode root = moexWebClient.get()
                    .uri(uri)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();

            if (root == null) {
                log.warn("Пустой ответ от MOEX ISS (instruments)");
                return Collections.emptyList();
            }

            List<Map<String, Object>> rows = parseBlock(root, "securities");

            List<InstrumentMessage> instruments = rows.stream()
                    .filter(row -> row.get("SECID") != null)
                    .map(row -> InstrumentMessage.builder()
                            .ticker(asString(row.get("SECID")))
                            .shortName(asString(row.get("SHORTNAME")))
                            .fullName(asString(row.get("SECNAME")))
                            .type("STOCK")
                            .board("TQBR")
                            .currency("RUB")
                            .lotSize(toInteger(row.get("LOTSIZE")))
                            .faceValue(toBigDecimal(row.get("FACEVALUE")))
                            .build())
                    .collect(Collectors.toList());

            log.info("Получено {} инструментов с MOEX", instruments.size());
            return instruments;

        } catch (Exception e) {
            log.error("Ошибка при получении справочника инструментов с MOEX", e);
            return Collections.emptyList();
        }
    }

    /**
     * Получить дивидендный календарь по тикеру.
     *
     * @param ticker тикер инструмента
     * @return сырой JSON-ответ MOEX ISS
     */
    public JsonNode fetchDividends(String ticker) {
        try {
            String uri = "/securities/" + ticker + "/dividends.json?iss.meta=off";

            JsonNode root = moexWebClient.get()
                    .uri(uri)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();

            log.info("Получены дивиденды для {}", ticker);
            return root;

        } catch (Exception e) {
            log.error("Ошибка при получении дивидендов для {}", ticker, e);
            return null;
        }
    }

    // --- Приватные методы ---

    /**
     * Универсальный метод получения котировок с заданной доски.
     */
    private List<QuoteMessage> fetchBoardQuotes(List<String> tickers, String market, String board) {
        try {
            String uri = "/engines/stock/markets/" + market + "/boards/" + board + "/securities.json"
                    + "?iss.meta=off&iss.only=securities,marketdata"
                    + "&securities.columns=SECID,SHORTNAME,PREVPRICE"
                    + "&marketdata.columns=SECID,LAST,VOLTODAY,CHANGE,CHANGEPCT,UPDATETIME";

            JsonNode root = moexWebClient.get()
                    .uri(uri)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();

            if (root == null) {
                log.warn("Пустой ответ от MOEX ISS (quotes, board={})", board);
                return Collections.emptyList();
            }

            List<Map<String, Object>> securitiesRows = parseBlock(root, "securities");
            List<Map<String, Object>> marketDataRows = parseBlock(root, "marketdata");

            // Индексируем securities по SECID для быстрого поиска
            Map<String, Map<String, Object>> securitiesMap = securitiesRows.stream()
                    .filter(row -> row.get("SECID") != null)
                    .collect(Collectors.toMap(
                            row -> asString(row.get("SECID")),
                            Function.identity(),
                            (a, b) -> a));

            Set<String> tickerSet = new HashSet<>(tickers);

            List<QuoteMessage> quotes = marketDataRows.stream()
                    .filter(row -> row.get("SECID") != null)
                    .filter(row -> tickerSet.isEmpty() || tickerSet.contains(asString(row.get("SECID"))))
                    .filter(row -> row.get("LAST") != null) // Пропускаем инструменты без цены
                    .map(row -> {
                        String secId = asString(row.get("SECID"));
                        Map<String, Object> secRow = securitiesMap.get(secId);

                        return QuoteMessage.builder()
                                .ticker(secId)
                                .board(board)
                                .price(toBigDecimal(row.get("LAST")))
                                .previousClose(toBigDecimal(secRow != null ? secRow.get("PREVPRICE") : null))
                                .change(toBigDecimal(row.get("CHANGE")))
                                .changePercent(toBigDecimal(row.get("CHANGEPCT")))
                                .volume(toLong(row.get("VOLTODAY")))
                                .timestamp(LocalDateTime.now())
                                .build();
                    })
                    .collect(Collectors.toList());

            log.info("Получено {} котировок с MOEX (board={})", quotes.size(), board);
            return quotes;

        } catch (Exception e) {
            log.error("Ошибка при получении котировок с MOEX (board={})", board, e);
            return Collections.emptyList();
        }
    }

    /**
     * Разбирает блок MOEX ISS ответа в список Map.
     * Маппит columns + data в формат: [{SECID=SBER, LAST=285.5, ...}, ...]
     */
    List<Map<String, Object>> parseBlock(JsonNode root, String blockName) {
        JsonNode block = root.get(blockName);
        if (block == null) return Collections.emptyList();

        JsonNode columns = block.get("columns");
        JsonNode data = block.get("data");
        if (columns == null || data == null) return Collections.emptyList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (JsonNode row : data) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (int i = 0; i < columns.size() && i < row.size(); i++) {
                map.put(columns.get(i).asText(), nodeToValue(row.get(i)));
            }
            result.add(map);
        }
        return result;
    }

    private Object nodeToValue(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isIntegralNumber()) return node.longValue();
        if (node.isNumber()) return node.doubleValue();
        return node.asText();
    }

    private String asString(Object value) {
        return value != null ? value.toString() : null;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return BigDecimal.valueOf(((Number) value).doubleValue());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer toInteger(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).intValue();
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
