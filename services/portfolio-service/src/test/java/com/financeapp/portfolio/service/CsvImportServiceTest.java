package com.financeapp.portfolio.service;

import com.financeapp.portfolio.dto.ImportResultResponse;
import com.financeapp.portfolio.entity.Trade;
import com.financeapp.portfolio.entity.TradeSource;
import com.financeapp.portfolio.entity.TradeType;
import com.financeapp.portfolio.exception.CsvImportException;
import com.financeapp.portfolio.repository.ImportHistoryRepository;
import com.financeapp.portfolio.repository.TradeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit-тесты для CsvImportService.
 * Mockito изолирует сервис от БД и PortfolioCalculationService.
 */
@ExtendWith(MockitoExtension.class)
class CsvImportServiceTest {

    @Mock
    private TradeRepository tradeRepository;

    @Mock
    private ImportHistoryRepository importHistoryRepository;

    @Mock
    private PortfolioCalculationService calculationService;

    @InjectMocks
    private CsvImportService csvImportService;

    private static final Long USER_ID = 1L;

    // ==================== Успешный импорт ====================

    @Test
    @DisplayName("importTrades — валидный CSV импортирует все 5 сделок")
    void importTrades_validCsv_importsAllTrades() throws Exception {
        byte[] content = loadCsv("csv/valid_trades.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        // GAZP: нужен баланс для SELL (строка 5 — SELL 10 GAZP)
        // Строка 2 добавляет BUY 20 GAZP — значит баланс 20 из файла + 0 из БД
        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                anyLong(), anyString(), any(), anyInt(), any())).thenReturn(false);
        when(tradeRepository.findByUserIdAndTicker(USER_ID, "GAZP")).thenReturn(Collections.emptyList());

        ImportResultResponse result = csvImportService.importTrades(USER_ID, file);

        assertThat(result.getImported()).isEqualTo(5);
        assertThat(result.getSkipped()).isZero();
        assertThat(result.getDuplicates()).isZero();
        assertThat(result.getErrors()).isNull();

        // Проверяем что save вызвался 5 раз
        verify(tradeRepository, times(5)).save(any(Trade.class));

        // Проверяем пересчёт позиций для 3 уникальных тикеров
        verify(calculationService).recalculatePosition(USER_ID, "SBER");
        verify(calculationService).recalculatePosition(USER_ID, "GAZP");
        verify(calculationService).recalculatePosition(USER_ID, "LKOH");

        // Проверяем сохранение import_history
        verify(importHistoryRepository).save(any());
    }

    @Test
    @DisplayName("importTrades — проверяем source=CSV_IMPORT у сохранённых сделок")
    void importTrades_validCsv_setsSourceCsvImport() throws Exception {
        byte[] content = loadCsv("csv/valid_trades.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                anyLong(), anyString(), any(), anyInt(), any())).thenReturn(false);
        when(tradeRepository.findByUserIdAndTicker(USER_ID, "GAZP")).thenReturn(Collections.emptyList());

        csvImportService.importTrades(USER_ID, file);

        ArgumentCaptor<Trade> captor = ArgumentCaptor.forClass(Trade.class);
        verify(tradeRepository, atLeastOnce()).save(captor.capture());

        // Все сохранённые сделки должны иметь source = CSV_IMPORT
        for (Trade trade : captor.getAllValues()) {
            assertThat(trade.getSource()).isEqualTo(TradeSource.CSV_IMPORT);
        }
    }

    // ==================== Разделитель ';' ====================

    @Test
    @DisplayName("importTrades — CSV с разделителем ';' корректно парсится")
    void importTrades_semicolonSeparator_parsesCorrectly() throws Exception {
        byte[] content = loadCsv("csv/semicolon_separator.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                anyLong(), anyString(), any(), anyInt(), any())).thenReturn(false);

        ImportResultResponse result = csvImportService.importTrades(USER_ID, file);

        assertThat(result.getImported()).isEqualTo(2);
        assertThat(result.getSkipped()).isZero();
    }

    // ==================== Невалидные строки ====================

    @Test
    @DisplayName("importTrades — невалидные строки пропускаются, валидные импортируются")
    void importTrades_invalidRows_skipsInvalidImportsValid() throws Exception {
        byte[] content = loadCsv("csv/invalid_rows.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                anyLong(), anyString(), any(), anyInt(), any())).thenReturn(false);

        ImportResultResponse result = csvImportService.importTrades(USER_ID, file);

        // Только первая строка валидна (SBER BUY)
        assertThat(result.getImported()).isEqualTo(1);
        assertThat(result.getSkipped()).isEqualTo(5);
        assertThat(result.getErrors()).hasSize(5);
    }

    // ==================== Дубликаты ====================

    @Test
    @DisplayName("importTrades — дубликаты в БД пропускаются")
    void importTrades_duplicatesInDb_skipped() throws Exception {
        byte[] content = loadCsv("csv/duplicates.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        // Первый вызов — false (не дубликат), второй и далее — true (дубликат)
        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                eq(USER_ID), eq("SBER"), eq(LocalDate.of(2025, 1, 15)),
                eq(10), eq(new BigDecimal("265.50"))))
                .thenReturn(false)   // первая строка SBER — новая
                .thenReturn(true);   // вторая строка SBER — дубликат

        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                eq(USER_ID), eq("GAZP"), eq(LocalDate.of(2025, 2, 10)),
                eq(20), eq(new BigDecimal("180.00"))))
                .thenReturn(false)   // первая строка GAZP — новая
                .thenReturn(true);   // вторая строка GAZP — дубликат

        ImportResultResponse result = csvImportService.importTrades(USER_ID, file);

        assertThat(result.getImported()).isEqualTo(2);
        assertThat(result.getDuplicates()).isEqualTo(2);
        assertThat(result.getSkipped()).isEqualTo(2);
    }

    // ==================== SELL валидация ====================

    @Test
    @DisplayName("importTrades — SELL при недостатке бумаг пропускается с ошибкой")
    void importTrades_sellInsufficientQuantity_skippedWithError() throws Exception {
        // Файл: BUY 10 SBER, потом SELL 10 GAZP (а GAZP нет в портфеле и не было BUY в файле)
        String csv = "date,ticker,type,instrument_type,quantity,price,commission\n"
                + "2025-01-15,SBER,BUY,STOCK,10,265.50,5.30\n"
                + "2025-01-20,GAZP,SELL,STOCK,10,180.00,0\n";
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", csv.getBytes());

        when(tradeRepository.existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
                anyLong(), anyString(), any(), anyInt(), any())).thenReturn(false);
        when(tradeRepository.findByUserIdAndTicker(USER_ID, "GAZP")).thenReturn(Collections.emptyList());

        ImportResultResponse result = csvImportService.importTrades(USER_ID, file);

        assertThat(result.getImported()).isEqualTo(1); // только SBER BUY
        assertThat(result.getSkipped()).isEqualTo(1);  // GAZP SELL пропущена
        assertThat(result.getErrors()).hasSize(1);
        assertThat(result.getErrors().get(0)).contains("GAZP").contains("недостаточно");
    }

    // ==================== Пустой файл ====================

    @Test
    @DisplayName("importTrades — пустой файл (только заголовок) бросает CsvImportException")
    void importTrades_emptyFile_throwsException() throws Exception {
        byte[] content = loadCsv("csv/empty.csv");
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", content);

        assertThatThrownBy(() -> csvImportService.importTrades(USER_ID, file))
                .isInstanceOf(CsvImportException.class)
                .hasMessageContaining("не содержит данных");
    }

    // ==================== Валидация файла ====================

    @Test
    @DisplayName("importTrades — файл без расширения .csv бросает CsvImportException")
    void importTrades_notCsvExtension_throwsException() {
        MockMultipartFile file = new MockMultipartFile("file", "trades.txt", "text/plain", "data".getBytes());

        assertThatThrownBy(() -> csvImportService.importTrades(USER_ID, file))
                .isInstanceOf(CsvImportException.class)
                .hasMessageContaining(".csv");
    }

    @Test
    @DisplayName("importTrades — пустой multipart-файл бросает CsvImportException")
    void importTrades_emptyMultipart_throwsException() {
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", new byte[0]);

        assertThatThrownBy(() -> csvImportService.importTrades(USER_ID, file))
                .isInstanceOf(CsvImportException.class)
                .hasMessageContaining("пуст");
    }

    // ==================== Отсутствие обязательных колонок ====================

    @Test
    @DisplayName("importTrades — отсутствие обязательной колонки бросает CsvImportException")
    void importTrades_missingRequiredColumn_throwsException() {
        String csv = "date,ticker,type\n2025-01-15,SBER,BUY\n";
        MockMultipartFile file = new MockMultipartFile("file", "trades.csv", "text/csv", csv.getBytes());

        assertThatThrownBy(() -> csvImportService.importTrades(USER_ID, file))
                .isInstanceOf(CsvImportException.class)
                .hasMessageContaining("Отсутствуют обязательные колонки");
    }

    // ==================== detectSeparator ====================

    @Test
    @DisplayName("detectSeparator — определяет ';' как разделитель")
    void detectSeparator_semicolon() {
        assertThat(csvImportService.detectSeparator("date;ticker;type\n")).isEqualTo(';');
    }

    @Test
    @DisplayName("detectSeparator — определяет ',' как разделитель")
    void detectSeparator_comma() {
        assertThat(csvImportService.detectSeparator("date,ticker,type\n")).isEqualTo(',');
    }

    // ==================== Helpers ====================

    private byte[] loadCsv(String path) throws Exception {
        return new ClassPathResource(path).getInputStream().readAllBytes();
    }
}
