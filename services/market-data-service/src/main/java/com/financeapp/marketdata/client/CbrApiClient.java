package com.financeapp.marketdata.client;

import com.financeapp.marketdata.dto.CurrencyRateMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Клиент для API ЦБ РФ.
 * Получает официальные курсы валют в формате XML (кодировка Windows-1251).
 * API бесплатный, без аутентификации, обновляется раз в сутки.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CbrApiClient {

    private final WebClient cbrWebClient;

    /** Целевые валюты для отслеживания */
    private static final Set<String> TARGET_CURRENCIES = Set.of("USD", "EUR", "CNY");

    private static final DateTimeFormatter CBR_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /**
     * Получить курсы валют от ЦБ РФ.
     * Фильтрует только целевые валюты (USD, EUR, CNY).
     *
     * @return список курсов валют
     */
    public List<CurrencyRateMessage> fetchCurrencyRates() {
        try {
            // Получаем сырые байты — XML в кодировке Windows-1251
            byte[] xmlBytes = cbrWebClient.get()
                    .retrieve()
                    .bodyToMono(byte[].class)
                    .block();

            if (xmlBytes == null) {
                log.warn("Пустой ответ от ЦБ РФ");
                return Collections.emptyList();
            }

            return parseRatesXml(xmlBytes);

        } catch (Exception e) {
            log.error("Ошибка при получении курсов валют от ЦБ РФ", e);
            return Collections.emptyList();
        }
    }

    /**
     * Парсинг XML ответа ЦБ РФ.
     * Видимость package-private для тестирования.
     */
    List<CurrencyRateMessage> parseRatesXml(byte[] xmlBytes) throws Exception {
        // Конвертируем Windows-1251 → UTF-8 String → обратно в байты для парсера
        String xml = new String(xmlBytes, Charset.forName("Windows-1251"));
        Document doc = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes()));

        // Дата курсов из атрибута корневого элемента
        String dateStr = doc.getDocumentElement().getAttribute("Date");
        LocalDate date = LocalDate.parse(dateStr, CBR_DATE_FORMAT);

        NodeList valuteNodes = doc.getElementsByTagName("Valute");
        List<CurrencyRateMessage> rates = new ArrayList<>();

        for (int i = 0; i < valuteNodes.getLength(); i++) {
            Element valute = (Element) valuteNodes.item(i);
            String charCode = getTextContent(valute, "CharCode");

            if (TARGET_CURRENCIES.contains(charCode)) {
                int nominal = Integer.parseInt(getTextContent(valute, "Nominal"));
                // ЦБ использует запятую как десятичный разделитель
                BigDecimal value = new BigDecimal(
                        getTextContent(valute, "Value").replace(",", "."));
                // Реальный курс = Value / Nominal (например, JPY: 59.34 за 100 иен)
                BigDecimal rate = value.divide(
                        BigDecimal.valueOf(nominal), 4, RoundingMode.HALF_UP);

                rates.add(CurrencyRateMessage.builder()
                        .pair(charCode + "RUB")
                        .rate(rate)
                        .date(date)
                        .source("CBR")
                        .build());
            }
        }

        log.info("Получены курсы валют от ЦБ за {}: {} валют", date, rates.size());
        return rates;
    }

    private String getTextContent(Element parent, String tagName) {
        return parent.getElementsByTagName(tagName).item(0).getTextContent().trim();
    }
}
