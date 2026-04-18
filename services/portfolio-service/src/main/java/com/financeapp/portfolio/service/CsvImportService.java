package com.financeapp.portfolio.service;

import com.financeapp.portfolio.dto.ImportResultResponse;
import com.financeapp.portfolio.entity.*;
import com.financeapp.portfolio.exception.CsvImportException;
import com.financeapp.portfolio.repository.ImportHistoryRepository;
import com.financeapp.portfolio.repository.TradeRepository;
import com.opencsv.CSVParserBuilder;
import com.opencsv.CSVReader;
import com.opencsv.CSVReaderBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Сервис импорта сделок из CSV-файла.
 *
 * Логика:
 * 1. Валидация файла (не пустой, .csv)
 * 2. Определение разделителя (; или ,)
 * 3. Построчный парсинг с валидацией каждой строки
 * 4. Дедупликация (проверка по userId + ticker + date + quantity + price)
 * 5. Проверка SELL-сделок (хватает ли бумаг с учётом уже импортированных)
 * 6. Сохранение + пересчёт позиций
 * 7. Запись в import_history
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CsvImportService {

    private final TradeRepository tradeRepository;
    private final ImportHistoryRepository importHistoryRepository;
    private final PortfolioCalculationService calculationService;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    // Обязательные колонки CSV-файла
    private static final Set<String> REQUIRED_COLUMNS = Set.of("date", "ticker", "type", "quantity", "price");

    /**
     * Импортировать сделки из CSV-файла.
     * Весь импорт выполняется в одной транзакции — при ошибке откатывается всё.
     */
    @Transactional
    public ImportResultResponse importTrades(Long userId, MultipartFile file) {
        // 1. Валидация файла
        validateFile(file);

        List<String> errors = new ArrayList<>();
        int imported = 0;
        int skipped = 0;
        int duplicates = 0;
        Set<String> affectedTickers = new HashSet<>();

        // Карта: тикер → текущий баланс (для проверки SELL с учётом уже импортированных)
        Map<String, Integer> holdingsAdjustment = new HashMap<>();

        try {
            // 2. Читаем содержимое файла
            byte[] content = file.getBytes();
            String text = new String(content, detectCharset(content));

            // 3. Определяем разделитель
            char separator = detectSeparator(text);

            // 4. Парсинг CSV
            try (CSVReader reader = new CSVReaderBuilder(new StringReader(text))
                    .withCSVParser(new CSVParserBuilder().withSeparator(separator).build())
                    .build()) {

                // Читаем заголовок
                String[] header = reader.readNext();
                if (header == null || header.length == 0) {
                    throw new CsvImportException("CSV-файл пуст или не содержит заголовка");
                }

                // Нормализуем имена колонок (trim + lowercase)
                Map<String, Integer> columnIndex = buildColumnIndex(header);
                validateColumns(columnIndex);

                // 5. Обрабатываем строки
                String[] line;
                int lineNumber = 1; // заголовок = строка 0, данные начинаются с 1
                while ((line = reader.readNext()) != null) {
                    lineNumber++;

                    // Пропускаем пустые строки
                    if (isEmptyLine(line)) {
                        continue;
                    }

                    try {
                        Trade trade = parseLine(line, columnIndex, userId, lineNumber);

                        // Проверка дубликата в БД
                        if (tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                                userId, trade.getTicker(), trade.getTradeDate(),
                                trade.getQuantity(), trade.getPrice())) {
                            duplicates++;
                            skipped++;
                            continue;
                        }

                        // Проверка SELL — хватает ли бумаг
                        if (trade.getTradeType() == TradeType.SELL) {
                            int available = getCurrentHoldings(userId, trade.getTicker())
                                    + holdingsAdjustment.getOrDefault(trade.getTicker(), 0);
                            if (available < trade.getQuantity()) {
                                errors.add("Строка " + lineNumber + ": недостаточно бумаг " + trade.getTicker()
                                        + " для продажи (доступно: " + available + ", запрошено: " + trade.getQuantity() + ")");
                                skipped++;
                                continue;
                            }
                        }

                        // Сохраняем сделку
                        tradeRepository.save(trade);
                        imported++;
                        affectedTickers.add(trade.getTicker());

                        // Обновляем баланс для проверки последующих SELL
                        int adjustment = trade.getTradeType() == TradeType.BUY
                                ? trade.getQuantity() : -trade.getQuantity();
                        holdingsAdjustment.merge(trade.getTicker(), adjustment, Integer::sum);

                    } catch (Exception e) {
                        errors.add("Строка " + lineNumber + ": " + e.getMessage());
                        skipped++;
                    }
                }

                // Проверяем, что были данные (не только заголовок)
                if (imported == 0 && skipped == 0) {
                    throw new CsvImportException("CSV-файл не содержит данных (только заголовок)");
                }
            }

        } catch (CsvImportException e) {
            throw e;
        } catch (Exception e) {
            log.error("Ошибка при импорте CSV для пользователя {}", userId, e);
            throw new CsvImportException("Ошибка чтения CSV-файла: " + e.getMessage());
        }

        // 6. Пересчитываем позиции для всех затронутых тикеров
        for (String ticker : affectedTickers) {
            calculationService.recalculatePosition(userId, ticker);
        }

        // 7. Сохраняем запись в import_history
        String statusValue = errors.isEmpty() ? "COMPLETED" : "COMPLETED_WITH_ERRORS";
        ImportHistory history = ImportHistory.builder()
                .userId(userId)
                .filename(file.getOriginalFilename())
                .tradesImported(imported)
                .tradesSkipped(skipped)
                .status(statusValue)
                .errorDetails(errors.isEmpty() ? null : String.join("\n", errors))
                .importedAt(LocalDateTime.now())
                .build();
        importHistoryRepository.save(history);

        return ImportResultResponse.builder()
                .imported(imported)
                .skipped(skipped)
                .duplicates(duplicates)
                .errors(errors.isEmpty() ? null : errors)
                .build();
    }

    /**
     * Валидация загруженного файла: не пустой, расширение .csv.
     */
    void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw new CsvImportException("Загруженный файл пуст");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".csv")) {
            throw new CsvImportException("Файл должен иметь расширение .csv");
        }
    }

    /**
     * Определяем кодировку по BOM (UTF-8 BOM: EF BB BF). Fallback — UTF-8.
     */
    private String detectCharset(byte[] content) {
        if (content.length >= 3
                && content[0] == (byte) 0xEF
                && content[1] == (byte) 0xBB
                && content[2] == (byte) 0xBF) {
            return "UTF-8";
        }
        return "UTF-8";
    }

    /**
     * Определяем разделитель по первой строке: если есть ';' — используем ';', иначе ','.
     */
    char detectSeparator(String text) {
        String firstLine = text.split("\\R", 2)[0];
        return firstLine.contains(";") ? ';' : ',';
    }

    /**
     * Строим индекс колонок: имя → позиция.
     */
    private Map<String, Integer> buildColumnIndex(String[] header) {
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < header.length; i++) {
            // Убираем BOM и пробелы, приводим к lowercase
            String name = header[i].trim().toLowerCase().replace("\uFEFF", "");
            index.put(name, i);
        }
        return index;
    }

    /**
     * Проверяем наличие обязательных колонок.
     */
    private void validateColumns(Map<String, Integer> columnIndex) {
        List<String> missing = new ArrayList<>();
        for (String required : REQUIRED_COLUMNS) {
            if (!columnIndex.containsKey(required)) {
                missing.add(required);
            }
        }
        if (!missing.isEmpty()) {
            throw new CsvImportException("Отсутствуют обязательные колонки: " + String.join(", ", missing));
        }
    }

    /**
     * Проверка, что строка пустая (все ячейки пустые или пробелы).
     */
    private boolean isEmptyLine(String[] line) {
        for (String cell : line) {
            if (cell != null && !cell.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Парсинг одной строки CSV в Trade-сущность.
     */
    Trade parseLine(String[] line, Map<String, Integer> columnIndex, Long userId, int lineNumber) {
        String dateStr = getColumn(line, columnIndex, "date", lineNumber);
        String ticker = getColumn(line, columnIndex, "ticker", lineNumber);
        String typeStr = getColumn(line, columnIndex, "type", lineNumber);
        String quantityStr = getColumn(line, columnIndex, "quantity", lineNumber);
        String priceStr = getColumn(line, columnIndex, "price", lineNumber);

        // Опциональные колонки
        String commissionStr = getColumnOptional(line, columnIndex, "commission");
        String instrumentTypeStr = getColumnOptional(line, columnIndex, "instrument_type");

        // Парсим дату
        LocalDate tradeDate;
        try {
            tradeDate = LocalDate.parse(dateStr, DATE_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("неверный формат даты '" + dateStr + "' (ожидается yyyy-MM-dd)");
        }

        // Валидируем тикер
        if (ticker.isEmpty()) {
            throw new IllegalArgumentException("тикер не может быть пустым");
        }
        ticker = ticker.toUpperCase();

        // Парсим тип сделки
        TradeType tradeType;
        try {
            tradeType = TradeType.valueOf(typeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("неверный тип сделки '" + typeStr + "' (допустимо: BUY, SELL)");
        }

        // Парсим количество
        int quantity;
        try {
            quantity = Integer.parseInt(quantityStr);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("неверное количество '" + quantityStr + "'");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("количество должно быть положительным, получено: " + quantity);
        }

        // Парсим цену
        BigDecimal price;
        try {
            price = new BigDecimal(priceStr);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("неверная цена '" + priceStr + "'");
        }
        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("цена должна быть положительной, получено: " + price);
        }

        // Парсим комиссию (опционально, default = 0)
        BigDecimal commission = BigDecimal.ZERO;
        if (commissionStr != null && !commissionStr.isEmpty()) {
            try {
                commission = new BigDecimal(commissionStr);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("неверная комиссия '" + commissionStr + "'");
            }
        }

        // Парсим тип инструмента (опционально, default = STOCK)
        InstrumentType instrumentType = InstrumentType.STOCK;
        if (instrumentTypeStr != null && !instrumentTypeStr.isEmpty()) {
            try {
                instrumentType = InstrumentType.valueOf(instrumentTypeStr.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("неверный тип инструмента '" + instrumentTypeStr
                        + "' (допустимо: STOCK, BOND, ETF)");
            }
        }

        return Trade.builder()
                .userId(userId)
                .ticker(ticker)
                .instrumentType(instrumentType)
                .tradeType(tradeType)
                .quantity(quantity)
                .price(price)
                .commission(commission)
                .currency("RUB")
                .tradeDate(tradeDate)
                .source(TradeSource.CSV_IMPORT)
                .build();
    }

    /**
     * Получить значение обязательной колонки. Бросает исключение если пусто.
     */
    private String getColumn(String[] line, Map<String, Integer> columnIndex, String column, int lineNumber) {
        Integer idx = columnIndex.get(column);
        if (idx == null || idx >= line.length) {
            throw new IllegalArgumentException("отсутствует значение колонки '" + column + "'");
        }
        String value = line[idx].trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("пустое значение колонки '" + column + "'");
        }
        return value;
    }

    /**
     * Получить значение опциональной колонки. Возвращает null если отсутствует.
     */
    private String getColumnOptional(String[] line, Map<String, Integer> columnIndex, String column) {
        Integer idx = columnIndex.get(column);
        if (idx == null || idx >= line.length) {
            return null;
        }
        String value = line[idx].trim();
        return value.isEmpty() ? null : value;
    }

    /**
     * Получить текущее количество бумаг по тикеру из БД.
     */
    private int getCurrentHoldings(Long userId, String ticker) {
        List<Trade> trades = tradeRepository.findByUserIdAndTicker(userId, ticker);
        return trades.stream()
                .mapToInt(t -> t.getTradeType() == TradeType.BUY ? t.getQuantity() : -t.getQuantity())
                .sum();
    }
}
