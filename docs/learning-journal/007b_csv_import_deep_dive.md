# 007b. CSV Import — Глубокое погружение

**Дата:** 2026-03-13
**Шаг плана:** Шаг 3.3 — Импорт сделок из CSV в Portfolio Service
**Связанный журнал:** `007_csv_import.md` (краткая версия)

---

## 1. Пошаговая хронология реализации CSV-импорта

### Шаг 1. Добавление зависимости OpenCSV

**Что делали:** Добавили библиотеку `opencsv` в `services/portfolio-service/build.gradle.kts`.

**Изменение:**
```kotlin
// build.gradle.kts
dependencies {
    // ... существующие зависимости ...
    implementation("com.opencsv:opencsv:5.9")
}
```

**Зачем:** CSV — это не просто строки через запятую. Реальные файлы содержат:
- Поля в кавычках: `"Газпром, ПАО",GAZP,BUY`
- Запятые внутри кавычек: `"100,000.00"`
- Разные разделители (`,` и `;`)
- Экранированные кавычки: `"он сказал ""купи""`

Наивное `line.split(",")` сломается на любом из этих случаев. OpenCSV — зрелая библиотека, которая корректно обрабатывает все edge-cases RFC 4180.

**Результат:** Gradle скачал opencsv 5.9 и все транзитивные зависимости.

---

### Шаг 2. Создание таблицы import_history через Liquibase

**Что делали:** Создали новый changelog `003-create-import-history-table.yaml`.

**Зачем:** Нужно хранить историю каждого импорта — какой файл, сколько импортировано, какие ошибки. Это позволяет:
- Показывать пользователю историю загрузок
- Диагностировать проблемы (поле `error_details`)
- Аудитировать откуда пришли данные

**Созданная таблица:**
```yaml
# 003-create-import-history-table.yaml
- createTable:
    tableName: import_history
    columns:
      - column: { name: id,              type: bigint, autoIncrement: true, constraints: { primaryKey: true } }
      - column: { name: user_id,         type: bigint, constraints: { nullable: false } }
      - column: { name: filename,        type: varchar(255), constraints: { nullable: false } }
      - column: { name: broker,          type: varchar(100) }   # опционально, для будущих брокерских импортов
      - column: { name: trades_imported, type: int, defaultValueNumeric: 0 }
      - column: { name: trades_skipped,  type: int, defaultValueNumeric: 0 }
      - column: { name: status,          type: varchar(20), constraints: { nullable: false } }  # COMPLETED | COMPLETED_WITH_ERRORS
      - column: { name: error_details,   type: text }   # список ошибок через \n
      - column: { name: imported_at,     type: timestamp, defaultValueComputed: CURRENT_TIMESTAMP }
- createIndex:
    indexName: idx_import_history_user_id
    tableName: import_history
    columns: [user_id]
```

**Результат:** При старте приложения Liquibase создаёт таблицу.

---

### Шаг 3. Добавление поля `source` в таблицу trades

**Что делали:** Поле `source` уже было в таблице `trades` с момента создания Portfolio Service (changelog `001-create-trades-table.yaml`). Значение по умолчанию: `MANUAL`.

**Перечисление TradeSource:**
```java
// entity/TradeSource.java
public enum TradeSource {
    MANUAL,       // ручной ввод через POST /trades
    CSV_IMPORT    // импорт из файла через POST /trades/import
}
```

**Зачем:** Позволяет фильтровать сделки по источнику. Пользователь может захотеть посмотреть только ручные сделки или только импортированные.

---

### Шаг 4. Создание CsvImportException

**Что делали:** Создали кастомное исключение `exception/CsvImportException.java`.

```java
public class CsvImportException extends RuntimeException {
    public CsvImportException(String message) {
        super(message);
    }
}
```

**Зачем:** В Spring нужно различать типы ошибок, чтобы вернуть правильный HTTP-статус:
- `TradeNotFoundException` → 404
- `InsufficientQuantityException` → 400
- `CsvImportException` → 400 (но с другим сообщением)

Если бросать просто `RuntimeException`, GlobalExceptionHandler не сможет отличить ошибку импорта от любой другой ошибки и вернёт 500.

---

### Шаг 5. Создание ImportResultResponse DTO

**Что делали:** Создали DTO ответа `dto/ImportResultResponse.java`.

```java
@Getter @Setter @Builder
@JsonInclude(JsonInclude.Include.NON_NULL)  // не включает поля null в JSON
public class ImportResultResponse {
    private int imported;       // успешно импортировано
    private int skipped;        // пропущено (дубликаты + ошибки валидации)
    private int duplicates;     // из skipped — сколько именно дубликатов
    private List<String> errors; // список сообщений об ошибках (null если ошибок нет)
}
```

**Зачем `@JsonInclude(NON_NULL)`:** Если ошибок нет, поле `errors` будет `null`. Без аннотации JSON будет: `{"imported":5,"skipped":0,"duplicates":0,"errors":null}`. С аннотацией: `{"imported":5,"skipped":0,"duplicates":0}` — чище, клиенту не нужно проверять null.

---

### Шаг 6. Добавление метода дедупликации в TradeRepository

**Что делали:** Добавили метод в `repository/TradeRepository.java`.

```java
// Spring Data генерирует SQL из имени метода:
// SELECT COUNT(*) > 0 FROM trades
// WHERE user_id = ? AND ticker = ? AND trade_date = ? AND quantity = ? AND price = ?
boolean existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
        Long userId, String ticker, LocalDate tradeDate, Integer quantity, BigDecimal price);
```

**Почему 5 полей:** Это минимальный набор для уникальной идентификации сделки без внешнего идентификатора. Комиссия и тип инструмента в дедупликацию не включены, т.к. они могут незначительно отличаться при повторном экспорте, но сделка по сути та же.

---

### Шаг 7. Создание ImportHistoryRepository

**Что делали:** Создали `repository/ImportHistoryRepository.java`.

```java
// JpaRepository даёт save(), findById(), findAll() из коробки.
// Дополнительных методов не нужно — пишем просто интерфейс-маркер.
public interface ImportHistoryRepository extends JpaRepository<ImportHistory, Long> {
}
```

---

### Шаг 8. Реализация CsvImportService

**Что делали:** Создали основной сервис `service/CsvImportService.java` (~386 строк). Сервис реализует весь pipeline импорта.

**Детальный разбор — в разделе 5.**

---

### Шаг 9. Добавление endpoint в TradeController

**Что делали:** Добавили метод `importTrades` в `controller/TradeController.java`.

```java
@PostMapping("/import")
public ResponseEntity<ImportResultResponse> importTrades(
        @RequestHeader("X-User-Id") Long userId,
        @RequestParam("file") MultipartFile file) {
    ImportResultResponse result = csvImportService.importTrades(userId, file);
    return ResponseEntity.ok(result);
}
```

**Ключевые решения:**
- `@RequestParam("file")` — имя параметра формы (в curl: `-F "file=@trades.csv"`)
- `MultipartFile` — Spring-интерфейс для работы с загруженным файлом
- Возвращает 200 OK даже при частичном импорте (часть строк с ошибками)
- Возвращает 400 Bad Request если файл невалиден (через CsvImportException → GlobalExceptionHandler)

---

### Шаг 10. Обработка CsvImportException в GlobalExceptionHandler

**Что делали:** Добавили обработчик в `exception/GlobalExceptionHandler.java`.

```java
@ExceptionHandler(CsvImportException.class)
public ResponseEntity<ErrorResponse> handleCsvImport(CsvImportException ex) {
    ErrorResponse error = ErrorResponse.builder()
            .status(HttpStatus.BAD_REQUEST.value())
            .error("CSV Import Error")
            .message(ex.getMessage())
            .build();
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
}
```

---

### Шаг 11. Настройка лимита multipart в application.yml

**Что делали:** Добавили конфигурацию в `application.yml`.

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 10MB
      max-request-size: 10MB
```

**Зачем:** По умолчанию Spring Boot ограничивает размер multipart-запроса до 1MB. Для CSV-файлов с тысячами сделок этого мало. 10MB = примерно 50-100 тысяч строк.

---

### Шаг 12. Написание тестов (12 тестовых случаев)

**Что делали:** Создали `src/test/java/.../CsvImportServiceTest.java` и тестовые CSV-файлы в `src/test/resources/csv/`.

**Детальный разбор — в разделе 6.**

---

## 2. Проблемы и их решения

### Проблема 1: SELL-сделки в рамках одного файла

**Суть проблемы:** Файл может содержать такую последовательность:
```
2025-01-01,SBER,BUY,STOCK,20,265.00,0
2025-01-15,SBER,SELL,STOCK,10,270.00,0
```
При проверке строки с SELL: база данных не знает о BUY из этого же файла (сделка ещё не закоммичена в БД, т.к. мы внутри транзакции). Запрос `getCurrentHoldings()` вернёт 0.

**Почему возникает:** Хотя `@Transactional` открывает транзакцию, строки сохраняются через `tradeRepository.save()`, но при запросе `findByUserIdAndTicker()` JPA может использовать данные до flush'а. Но даже если flush происходит, проблема концептуальная: мы хотим проверять баланс с учётом файла.

**Решение:** `holdingsAdjustment` — HashMap в памяти, который накапливает изменения по тикерам в рамках текущего файла:

```java
Map<String, Integer> holdingsAdjustment = new HashMap<>();

// При успешном сохранении BUY SBER 20:
holdingsAdjustment.merge("SBER", +20, Integer::sum); // { "SBER": 20 }

// При проверке SELL SBER 10:
int available = getCurrentHoldings(userId, "SBER")        // 0 из БД (до этого файла)
        + holdingsAdjustment.getOrDefault("SBER", 0);     // +20 из файла
// available = 20, запрошено 10 → OK
```

**Как избежать в будущем:** Этот паттерн (in-memory accumulator внутри batch) типичен для ETL-процессов. Всегда думать: "учитывает ли моя проверка данные, которые я только что обработал в этой же итерации?"

---

### Проблема 2: BOM (Byte Order Mark) в UTF-8 файлах

**Суть проблемы:** Excel при сохранении CSV добавляет в начало файла невидимые байты: `0xEF 0xBB 0xBF`. При чтении эти байты попадают в первое имя колонки: `"\uFEFFdate"` вместо `"date"`. Валидация колонок падает с ошибкой "Отсутствует обязательная колонка: date".

**Почему возникает:** BOM — это сигнатура кодировки. Windows-приложения добавляют его, Unix-приложения обычно нет. Java `new String(bytes, "UTF-8")` не удаляет BOM автоматически.

**Решение:** В `buildColumnIndex()` удаляем BOM-символ при нормализации имён колонок:

```java
private Map<String, Integer> buildColumnIndex(String[] header) {
    Map<String, Integer> index = new HashMap<>();
    for (int i = 0; i < header.length; i++) {
        String name = header[i]
                .trim()
                .toLowerCase()
                .replace("\uFEFF", "");  // удаляем BOM-символ если есть
        index.put(name, i);
    }
    return index;
}
```

**Как избежать:** При обработке любого текстового файла "от пользователя" всегда проверять наличие BOM. Особенно актуально для Excel-экспортов.

---

### Проблема 3: BigDecimal.divide без scale при VWAP расчётах

**Суть проблемы:** При пересчёте позиций после импорта (вызов `calculationService.recalculatePosition()`) сервис мог упасть с `ArithmeticException: Non-terminating decimal expansion`.

**Почему возникает:** `BigDecimal.divide(other)` без указания scale бросает исключение, если результат — бесконечная дробь (например, 1/3 = 0.333...).

**Решение:** В `PortfolioCalculationService` при VWAP расчёте используется:
```java
BigDecimal.divide(other, 6, RoundingMode.HALF_UP)  // scale=6, округление
```
Это было решено ранее при реализации Portfolio Service. CSV-импорт унаследовал корректную реализацию.

**Как избежать:** Всегда использовать `BigDecimal.divide(divisor, scale, roundingMode)` с тремя аргументами.

---

### Проблема 4: Порядок обработки multipart-файла

**Суть проблемы:** `file.getInputStream()` можно прочитать только один раз — после чтения поток закрывается. Если в одном методе сначала читать поток для определения кодировки, потом снова для парсинга — второй раз вернёт пустоту.

**Решение:** Читаем файл один раз в байтовый массив:
```java
byte[] content = file.getBytes();  // читаем ВСЁ в память
String text = new String(content, detectCharset(content)); // используем байты для определения кодировки
// далее работаем со String text
```

**Как избежать:** `MultipartFile.getBytes()` (читает всё в память) vs `MultipartFile.getInputStream()` (поток, одноразовый). Для файлов до 10MB безопаснее использовать `getBytes()`.

---

## 3. Структура кода CSV-импорта

### Обзор классов

```
CsvImportService
    ├── использует TradeRepository          (save, existsBy..., findByUserIdAndTicker)
    ├── использует ImportHistoryRepository  (save истории)
    └── использует PortfolioCalculationService (пересчёт позиций)

TradeController
    └── делегирует csvImportService.importTrades()

ImportHistory       (entity)    ← таблица import_history в БД
ImportResultResponse (dto)      ← JSON-ответ API
CsvImportException  (exception) ← ошибки уровня файла (400 Bad Request)
TradeSource         (enum)      ← MANUAL | CSV_IMPORT
```

### CsvImportService

**Зачем:** Orchestrator всего pipeline импорта. Содержит всю логику: от "принять файл" до "записать результат в БД".

**Почему отдельный сервис, а не метод в TradeService:** Single Responsibility Principle. `TradeService` = управление одной сделкой (CRUD). `CsvImportService` = массовая загрузка из файла (ETL). Разные ответственности, разные зависимости (MultipartFile, OpenCSV, ImportHistoryRepository).

**Ключевые методы:**

| Метод | Видимость | Что делает |
|-------|-----------|------------|
| `importTrades(userId, file)` | public | Главный метод: весь pipeline, @Transactional |
| `validateFile(file)` | package-private | Проверяет размер и расширение .csv |
| `detectSeparator(text)` | package-private | Определяет , или ; по первой строке |
| `detectCharset(content)` | private | Определяет кодировку по BOM |
| `buildColumnIndex(header)` | private | Строит Map: имя_колонки → индекс |
| `validateColumns(columnIndex)` | private | Проверяет наличие обязательных колонок |
| `parseLine(line, columnIndex, userId, lineNumber)` | package-private | Парсит одну строку в Trade-сущность |
| `getColumn(...)` | private | Получает значение обязательной колонки |
| `getColumnOptional(...)` | private | Получает значение опциональной колонки |
| `getCurrentHoldings(userId, ticker)` | private | Текущий баланс из БД |
| `isEmptyLine(line)` | private | Проверяет что строка пустая |

**Почему `validateFile` и `detectSeparator` и `parseLine` — package-private (без `private`):** Чтобы тестировать их напрямую в unit-тестах без рефлексии. В Java тесты в том же пакете (`com.financeapp.portfolio.service`) имеют доступ к package-private методам. Это компромисс: инкапсуляция vs тестируемость.

### ImportHistory (Entity)

**Зачем:** Персистентная запись каждого импорта. Позволяет восстановить "что и когда было загружено" без анализа самих сделок.

**Поля и их назначение:**

| Поле | Тип | Назначение |
|------|-----|------------|
| `id` | Long | PK, автоинкремент |
| `userId` | Long | Чей импорт |
| `filename` | String | Оригинальное имя файла (из `file.getOriginalFilename()`) |
| `broker` | String | Опционально: брокер (Тинькофф, Сбербанк и т.д.) — для будущих парсеров |
| `tradesImported` | Integer | Успешно импортировано |
| `tradesSkipped` | Integer | Пропущено (дубликаты + ошибки) |
| `status` | String | `COMPLETED` или `COMPLETED_WITH_ERRORS` |
| `errorDetails` | String (text) | Все сообщения об ошибках через `\n` |
| `importedAt` | LocalDateTime | Время импорта |

### ImportResultResponse (DTO)

**Зачем:** Возвращает пользователю краткий итог импорта. Отличается от `ImportHistory` тем, что это временный ответ API (не хранится в БД), содержит `List<String> errors` (для отображения клиенту), не содержит технических полей (id, userId).

### CsvImportException (Exception)

**Зачем:** Сигнализирует об ошибке уровня всего файла (в отличие от ошибок отдельных строк, которые собираются в `errors` и не прерывают импорт). Перехватывается `GlobalExceptionHandler` → возвращает 400 Bad Request.

**Когда бросается:**
- Файл пустой (`isEmpty()`)
- Расширение не `.csv`
- Файл содержит только заголовок (нет данных)
- Отсутствуют обязательные колонки
- IO-ошибка при чтении файла

### TradeSource (Enum)

**Зачем:** Позволяет отфильтровать сделки по источнику в БД:
```sql
SELECT * FROM trades WHERE user_id = 1 AND source = 'CSV_IMPORT';
```

**Как устанавливается:** В методе `parseLine()` при создании Trade-объекта:
```java
return Trade.builder()
        // ...
        .source(TradeSource.CSV_IMPORT)  // всегда CSV_IMPORT для импортированных сделок
        .build();
```

---

## 4. Как пользоваться импортом — полная инструкция

### Вызов endpoint

**Endpoint:** `POST /api/v1/portfolio/trades/import`

**Через API Gateway (порт 8080) — нужен JWT-токен:**
```bash
# 1. Получаем токен
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"password"}' \
  | jq -r '.accessToken')

# 2. Импортируем CSV
curl -X POST http://localhost:8080/api/v1/portfolio/trades/import \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@/path/to/trades.csv"
```

**Напрямую к Portfolio Service (порт 8082) — без JWT (для разработки):**
```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades/import \
  -H "X-User-Id: 1" \
  -F "file=@/path/to/trades.csv"
```

> **Важно:** Заголовок `X-User-Id` в реальной системе проставляет API Gateway после валидации JWT-токена. Напрямую к Portfolio Service обращаться только при локальной разработке/отладке.

---

### Ожидаемый формат CSV

**Кодировка:** UTF-8 (с BOM или без — оба варианта поддерживаются)

**Разделитель:** `,` (запятая) или `;` (точка с запятой) — определяется автоматически по первой строке

**Обязательные колонки** (порядок не важен, регистр не важен):

| Колонка | Тип | Формат | Пример |
|---------|-----|--------|--------|
| `date` | дата | `yyyy-MM-dd` | `2025-01-15` |
| `ticker` | строка | латиница, до 20 символов | `SBER`, `GAZP` |
| `type` | строка | `BUY` или `SELL` (регистр не важен) | `BUY`, `sell` |
| `quantity` | целое число | положительное | `10`, `100` |
| `price` | число | положительное, точка как разделитель | `265.50`, `4500` |

**Опциональные колонки:**

| Колонка | Тип | Допустимые значения | По умолчанию |
|---------|-----|---------------------|-------------|
| `instrument_type` | строка | `STOCK`, `BOND`, `ETF` (регистр не важен) | `STOCK` |
| `commission` | число | неотрицательное | `0` |

---

### Пример валидного CSV-файла

```csv
date,ticker,type,instrument_type,quantity,price,commission
2025-01-15,SBER,BUY,STOCK,10,265.50,5.30
2025-02-10,GAZP,BUY,STOCK,20,180.00,0
2025-03-01,LKOH,BUY,BOND,5,4500.00,10.00
2025-03-15,SBER,BUY,STOCK,5,270.00,3.00
2025-04-01,GAZP,SELL,STOCK,10,195.00,4.50
2025-05-10,VTBR,BUY,ETF,100,0.047,0
```

**Тот же файл с разделителем `;`:**
```csv
date;ticker;type;instrument_type;quantity;price;commission
2025-01-15;SBER;BUY;STOCK;10;265.50;5.30
2025-02-10;GAZP;BUY;STOCK;20;180.00;0
```

---

### Примеры ответов API

#### Успешный полный импорт (все строки импортированы)

**HTTP 200 OK**
```json
{
  "imported": 5,
  "skipped": 0,
  "duplicates": 0
}
```
> Поле `errors` отсутствует (т.к. `@JsonInclude(NON_NULL)`)

#### Частичный импорт (часть строк с ошибками)

**HTTP 200 OK**
```json
{
  "imported": 3,
  "skipped": 3,
  "duplicates": 1,
  "errors": [
    "Строка 3: неверный формат даты 'invalid-date' (ожидается yyyy-MM-dd)",
    "Строка 5: неверный тип сделки 'INVALID' (допустимо: BUY, SELL)"
  ]
}
```
> `skipped = duplicates + строки_с_ошибками_валидации`. Здесь `skipped=3 = 1 дубликат + 2 ошибки`.

#### SELL при недостатке бумаг

**HTTP 200 OK**
```json
{
  "imported": 1,
  "skipped": 1,
  "duplicates": 0,
  "errors": [
    "Строка 3: недостаточно бумаг GAZP для продажи (доступно: 0, запрошено: 10)"
  ]
}
```

#### Невалидный файл — не CSV

**HTTP 400 Bad Request**
```json
{
  "status": 400,
  "error": "CSV Import Error",
  "message": "Файл должен иметь расширение .csv"
}
```

#### Невалидный файл — пустой (0 байт)

**HTTP 400 Bad Request**
```json
{
  "status": 400,
  "error": "CSV Import Error",
  "message": "Загруженный файл пуст"
}
```

#### Файл только с заголовком (нет строк данных)

**HTTP 400 Bad Request**
```json
{
  "status": 400,
  "error": "CSV Import Error",
  "message": "CSV-файл не содержит данных (только заголовок)"
}
```

#### Отсутствуют обязательные колонки

**HTTP 400 Bad Request**
```json
{
  "status": 400,
  "error": "CSV Import Error",
  "message": "Отсутствуют обязательные колонки: quantity, price"
}
```

---

### Проверка результата — curl к /trades

```bash
# Получить все сделки (с пагинацией)
curl http://localhost:8082/api/v1/portfolio/trades \
  -H "X-User-Id: 1"

# Ответ: Page<TradeResponse>
{
  "content": [
    {
      "id": 1,
      "ticker": "SBER",
      "tradeType": "BUY",
      "quantity": 10,
      "price": 265.50,
      "tradeDate": "2025-01-15",
      "source": "CSV_IMPORT"
    }
  ],
  "totalElements": 5,
  "totalPages": 1
}
```

### Проверка через SQL

```sql
-- Все сделки конкретного пользователя, импортированные через CSV
SELECT id, ticker, trade_type, quantity, price, trade_date, source, created_at
FROM trades
WHERE user_id = 1 AND source = 'CSV_IMPORT'
ORDER BY trade_date;

-- История импортов пользователя
SELECT id, filename, trades_imported, trades_skipped, status, error_details, imported_at
FROM import_history
WHERE user_id = 1
ORDER BY imported_at DESC;

-- Проверка позиций после импорта
SELECT ticker, quantity, average_price, total_value
FROM portfolio_positions
WHERE user_id = 1;
```

---

## 5. Логика обработки CSV

### Pipeline обработки (полная схема)

```
MultipartFile (HTTP запрос)
    │
    ▼
validateFile()
├── isEmpty() → CsvImportException("Загруженный файл пуст")
└── !endsWith(".csv") → CsvImportException("Файл должен иметь расширение .csv")
    │
    ▼
file.getBytes() → byte[]
    │
    ▼
detectCharset(bytes)
├── BOM: EF BB BF → "UTF-8"
└── нет BOM → "UTF-8" (fallback)
    │
    ▼
new String(bytes, charset) → String text
    │
    ▼
detectSeparator(text)
├── firstLine.contains(";") → ';'
└── иначе → ','
    │
    ▼
CSVReaderBuilder(new StringReader(text)).withCSVParser(...separator...).build()
    │
    ▼
reader.readNext() → String[] header
├── header == null или пустой → CsvImportException("CSV-файл пуст...")
    │
    ▼
buildColumnIndex(header) → Map<String, Integer>
  (trim + toLowerCase + remove BOM для каждой колонки)
    │
    ▼
validateColumns(columnIndex)
└── отсутствующие обязательные → CsvImportException("Отсутствуют...")
    │
    ▼
цикл while (line = reader.readNext()) != null:
    │
    ├── isEmptyLine(line) → continue (пропустить)
    │
    ├── parseLine(line, columnIndex, userId, lineNumber)
    │   ├── дата: LocalDate.parse() → DateTimeParseException → IllegalArgumentException
    │   ├── ticker: trim + toUpperCase, empty → IllegalArgumentException
    │   ├── type: TradeType.valueOf() → IllegalArgumentException
    │   ├── quantity: Integer.parseInt(), > 0 → IllegalArgumentException
    │   ├── price: new BigDecimal(), > 0 → IllegalArgumentException
    │   ├── commission: optional, BigDecimal, default=0
    │   ├── instrument_type: optional, InstrumentType.valueOf(), default=STOCK
    │   └── return Trade (source=CSV_IMPORT, currency="RUB")
    │
    ├── existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice()
    │   └── true → duplicates++, skipped++, continue
    │
    ├── if SELL: getCurrentHoldings() + holdingsAdjustment
    │   └── available < quantity → errors.add(), skipped++, continue
    │
    ├── tradeRepository.save(trade) → imported++
    ├── affectedTickers.add(ticker)
    └── holdingsAdjustment.merge(ticker, ±quantity, Integer::sum)
    │
    ▼
if (imported == 0 && skipped == 0) → CsvImportException("не содержит данных")
    │
    ▼
for ticker in affectedTickers:
    calculationService.recalculatePosition(userId, ticker)
    │
    ▼
importHistoryRepository.save(ImportHistory{...})
    │
    ▼
return ImportResultResponse{imported, skipped, duplicates, errors}
```

---

### Определение разделителя

```java
char detectSeparator(String text) {
    String firstLine = text.split("\\R", 2)[0]; // \\R = \r\n, \n, \r — любой перенос строки
    return firstLine.contains(";") ? ';' : ',';
}
```

**Логика:** Смотрим только на первую строку (заголовок). Если там есть символ `;` — считаем разделителем точку с запятой. Иначе — запятую.

**Ограничение:** Не обрабатывает TAB-разделитель (`.tsv`). Не обрабатывает случай, когда `;` встречается в значении поля (но в заголовке это маловероятно).

---

### Определение кодировки

```java
private String detectCharset(byte[] content) {
    if (content.length >= 3
            && content[0] == (byte) 0xEF
            && content[1] == (byte) 0xBB
            && content[2] == (byte) 0xBF) {
        return "UTF-8";  // UTF-8 BOM
    }
    return "UTF-8";  // default fallback
}
```

**Текущее состояние:** Метод всегда возвращает `"UTF-8"`. BOM-детекция есть, но разных кодировок пока не обрабатывается (обе ветки возвращают `"UTF-8"`). Это сознательное упрощение для MVP — большинство современных инструментов экспортируют в UTF-8.

**Ограничение:** Файлы в Windows-1251 (часто генерируются старыми брокерскими приложениями) не будут корректно прочитаны. В будущем можно добавить библиотеку `juniversalchardet` для автоматического определения кодировки.

---

### Маппинг колонок CSV → поля Trade

| Колонка CSV | Поле Trade | Тип | Обязательная | Валидация | Default |
|-------------|------------|-----|--------------|-----------|---------|
| `date` | `tradeDate` | `LocalDate` | Да | `yyyy-MM-dd` | — |
| `ticker` | `ticker` | `String` | Да | не пустой, toUpperCase | — |
| `type` | `tradeType` | `TradeType` | Да | `BUY` или `SELL` (case-insensitive) | — |
| `quantity` | `quantity` | `Integer` | Да | положительное целое | — |
| `price` | `price` | `BigDecimal` | Да | положительное | — |
| `instrument_type` | `instrumentType` | `InstrumentType` | Нет | `STOCK`, `BOND`, `ETF` | `STOCK` |
| `commission` | `commission` | `BigDecimal` | Нет | неотрицательное | `0` |
| — | `currency` | `String` | — | — | `"RUB"` (хардкод) |
| — | `source` | `TradeSource` | — | — | `CSV_IMPORT` |

---

### Валидации каждой строки

Каждая из следующих ошибок приводит к пропуску строки (skipped++) и добавлению сообщения в errors:

1. **Отсутствует значение обязательной колонки** (пустая ячейка):
   `"Строка 3: пустое значение колонки 'ticker'"`

2. **Неверный формат даты:**
   `"Строка 3: неверный формат даты '15.01.2025' (ожидается yyyy-MM-dd)"`

3. **Пустой тикер:**
   `"Строка 3: тикер не может быть пустым"`

4. **Неверный тип сделки:**
   `"Строка 3: неверный тип сделки 'PURCHASE' (допустимо: BUY, SELL)"`

5. **Нечисловое количество:**
   `"Строка 3: неверное количество 'десять'"`

6. **Отрицательное или нулевое количество:**
   `"Строка 3: количество должно быть положительным, получено: -5"`

7. **Нечисловая цена:**
   `"Строка 3: неверная цена 'abc'"`

8. **Отрицательная или нулевая цена:**
   `"Строка 3: цена должна быть положительной, получено: -100"`

9. **Нечисловая комиссия:**
   `"Строка 3: неверная комиссия 'abc'"`

10. **Неверный тип инструмента:**
    `"Строка 3: неверный тип инструмента 'FUTURES' (допустимо: STOCK, BOND, ETF)"`

11. **SELL при недостатке бумаг:**
    `"Строка 3: недостаточно бумаг GAZP для продажи (доступно: 5, запрошено: 10)"`

---

### Дедупликация

**Ключ дубликата:** 5 полей: `userId + ticker + tradeDate + quantity + price`

**SQL, который генерирует Spring Data:**
```sql
SELECT COUNT(*) > 0 FROM trades
WHERE user_id = ?
  AND ticker = ?
  AND trade_date = ?
  AND quantity = ?
  AND price = ?
```

**Что не входит в ключ:**
- `commission` — может чуть отличаться при повторном экспорте
- `instrument_type` — может не указываться в файле
- `source` — нас не интересует, ручная или импортная сделка

**Поведение при дубликате:**
- `duplicates++`, `skipped++`
- Сообщение об ошибке в `errors` **не добавляется** — дубликат это не ошибка, а ожидаемая ситуация
- Ответ содержит отдельный счётчик `duplicates`

---

### Что происходит при ошибке в одной строке

**Принцип: fail-soft (мягкая обработка ошибок).**

```java
try {
    Trade trade = parseLine(line, columnIndex, userId, lineNumber);
    // ... дедупликация ...
    // ... SELL проверка ...
    tradeRepository.save(trade);
    imported++;
} catch (Exception e) {
    errors.add("Строка " + lineNumber + ": " + e.getMessage());
    skipped++;
    // continue к следующей строке
}
```

Весь импорт **не прерывается**. Невалидная строка пропускается, обработка продолжается со следующей строки. В конце пользователь получает полный отчёт.

**Исключение:** Ошибки уровня файла (не строки) прерывают весь импорт:
- Пустой файл
- Неверное расширение
- Отсутствуют обязательные колонки

---

### Подсчёт статистики

```
imported   = количество успешно сохранённых сделок
skipped    = duplicates + строки_с_ошибками_валидации + строки_с_недостатком_бумаг
duplicates = подмножество skipped: строки, совпавшие с уже существующими в БД
errors     = список текстовых сообщений (только для ошибок валидации и SELL-проверки,
             НЕ для дубликатов)
```

**Пример:** Файл из 10 строк: 6 успешных, 2 дубликата, 2 с ошибкой формата:
```json
{ "imported": 6, "skipped": 4, "duplicates": 2, "errors": ["Строка 3: ...", "Строка 7: ..."] }
```

---

## 6. Тесты CSV-импорта

### Структура тестов

```
CsvImportServiceTest — @ExtendWith(MockitoExtension.class)
    │
    ├── @Mock TradeRepository
    ├── @Mock ImportHistoryRepository
    ├── @Mock PortfolioCalculationService
    └── @InjectMocks CsvImportService
```

Все зависимости замокированы — тесты изолированы от БД, Kafka, реальных сервисов.

### Список тестов (12 тестовых случаев)

#### Группа 1: Успешный импорт

**`importTrades_validCsv_importsAllTrades`**
- **Цель:** Happy path — все 5 строк импортируются успешно
- **CSV:** `valid_trades.csv` (5 строк: 4 BUY, 1 SELL GAZP)
- **Moки:** `existsBy...` → false (нет дубликатов), `findByUserIdAndTicker("GAZP")` → пустой список (нет GAZP в БД)
- **Проверки:**
  - `imported == 5`, `skipped == 0`, `duplicates == 0`, `errors == null`
  - `save()` вызван ровно 5 раз
  - `recalculatePosition()` вызван для SBER, GAZP, LKOH (3 уникальных тикера)
  - `importHistoryRepository.save()` вызван

**`importTrades_validCsv_setsSourceCsvImport`**
- **Цель:** Все сохранённые сделки имеют `source = CSV_IMPORT`
- **Инструмент:** `ArgumentCaptor<Trade>` — перехватывает объекты, переданные в `save()`
- **Паттерн:**
  ```java
  ArgumentCaptor<Trade> captor = ArgumentCaptor.forClass(Trade.class);
  verify(tradeRepository, atLeastOnce()).save(captor.capture());
  for (Trade trade : captor.getAllValues()) {
      assertThat(trade.getSource()).isEqualTo(TradeSource.CSV_IMPORT);
  }
  ```

#### Группа 2: Разделитель

**`importTrades_semicolonSeparator_parsesCorrectly`**
- **Цель:** CSV с `;` как разделителем корректно парсится
- **CSV:** `semicolon_separator.csv` (2 строки)
- **Проверка:** `imported == 2`, `skipped == 0`

#### Группа 3: Невалидные строки

**`importTrades_invalidRows_skipsInvalidImportsValid`**
- **Цель:** Невалидные строки пропускаются, валидные импортируются
- **CSV:** `invalid_rows.csv` — 1 валидная + 5 с ошибками
- **Проверка:** `imported == 1`, `skipped == 5`, `errors.size() == 5`

#### Группа 4: Дедупликация

**`importTrades_duplicatesInDb_skipped`**
- **Цель:** Строки, уже существующие в БД, пропускаются с подсчётом `duplicates`
- **CSV:** `duplicates.csv` — 4 строки (SBER и GAZP, каждый дважды)
- **Моки:** Первое вхождение → false, второе → true для каждого тикера
- **Проверка:** `imported == 2`, `duplicates == 2`, `skipped == 2`

#### Группа 5: SELL-валидация

**`importTrades_sellInsufficientQuantity_skippedWithError`**
- **Цель:** SELL при нехватке бумаг пропускается с ошибкой
- **CSV:** inline-строка: BUY 10 SBER, SELL 10 GAZP (GAZP никогда не покупался)
- **Мок:** `findByUserIdAndTicker("GAZP")` → пустой список
- **Проверка:** `imported == 1` (только SBER BUY), `errors[0]` содержит "GAZP" и "недостаточно"

#### Группа 6: Ошибки валидации файла

**`importTrades_emptyFile_throwsException`**
- CSV только с заголовком, нет строк данных
- Ожидается `CsvImportException` с "не содержит данных"

**`importTrades_notCsvExtension_throwsException`**
- Файл `trades.txt`
- Ожидается `CsvImportException` с ".csv"

**`importTrades_emptyMultipart_throwsException`**
- Файл с 0 байт
- Ожидается `CsvImportException` с "пуст"

**`importTrades_missingRequiredColumn_throwsException`**
- CSV без колонок `quantity` и `price`: `"date,ticker,type\n2025-01-15,SBER,BUY\n"`
- Ожидается `CsvImportException` с "Отсутствуют обязательные колонки"

#### Группа 7: Unit-тесты вспомогательных методов

**`detectSeparator_semicolon`**
- `csvImportService.detectSeparator("date;ticker;type\n")` → `';'`

**`detectSeparator_comma`**
- `csvImportService.detectSeparator("date,ticker,type\n")` → `','`

---

### Тестовые CSV-файлы

#### `src/test/resources/csv/valid_trades.csv`

```csv
date,ticker,type,instrument_type,quantity,price,commission
2025-01-15,SBER,BUY,STOCK,10,265.50,5.30
2025-02-10,GAZP,BUY,STOCK,20,180.00,0
2025-03-01,LKOH,BUY,BOND,5,4500.00,10.00
2025-03-15,SBER,BUY,STOCK,5,270.00,3.00
2025-04-01,GAZP,SELL,STOCK,10,195.00,4.50
```

**Покрывает:** Все 3 тикера (SBER, GAZP, LKOH), разные типы инструментов (STOCK, BOND), SELL с предварительным BUY в файле, различные значения комиссии.

#### `src/test/resources/csv/semicolon_separator.csv`

```csv
date;ticker;type;instrument_type;quantity;price;commission
2025-01-15;SBER;BUY;STOCK;10;265.50;5.30
2025-02-10;GAZP;BUY;STOCK;20;180.00;0
```

**Покрывает:** Разделитель `;`.

#### `src/test/resources/csv/invalid_rows.csv`

```csv
date,ticker,type,instrument_type,quantity,price,commission
2025-01-15,SBER,BUY,STOCK,10,265.50,5.30       ← ВАЛИДНАЯ
invalid-date,GAZP,BUY,STOCK,20,180.00,0          ← ОШИБКА: неверный формат даты
2025-03-01,,BUY,STOCK,5,4500.00,10.00            ← ОШИБКА: пустой тикер
2025-03-15,LKOH,INVALID,STOCK,5,270.00,3.00      ← ОШИБКА: неверный тип сделки
2025-04-01,AFLT,BUY,STOCK,-5,100.00,0            ← ОШИБКА: отрицательное количество
2025-04-10,VTBR,BUY,STOCK,10,abc,0               ← ОШИБКА: нечисловая цена
```

**Покрывает:** 5 различных типов ошибок валидации строки.

#### `src/test/resources/csv/duplicates.csv`

```csv
date,ticker,type,instrument_type,quantity,price,commission
2025-01-15,SBER,BUY,STOCK,10,265.50,5.30    ← уникальная
2025-01-15,SBER,BUY,STOCK,10,265.50,5.30    ← дубликат строки выше
2025-02-10,GAZP,BUY,STOCK,20,180.00,0       ← уникальная
2025-02-10,GAZP,BUY,STOCK,20,180.00,0       ← дубликат строки выше
```

**Покрывает:** Дедупликацию (идентичные строки в одном файле + дубликаты в БД).

#### `src/test/resources/csv/empty.csv`

```csv
date,ticker,type,instrument_type,quantity,price,commission
```

**Покрывает:** Файл только с заголовком, без строк данных → `CsvImportException`.

---

### Как запустить тесты

```bash
# Только тесты CsvImportService
cd services/portfolio-service
../../../gradlew test --tests "com.financeapp.portfolio.service.CsvImportServiceTest"

# Все тесты Portfolio Service (23 теста: 11 + 12)
../../../gradlew test
```

---

## 7. Модель данных (только импорт)

### Таблица `import_history`

```sql
CREATE TABLE import_history (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL,
    filename        VARCHAR(255) NOT NULL,
    broker          VARCHAR(100),           -- для будущих брокерских парсеров
    trades_imported INT          DEFAULT 0,
    trades_skipped  INT          DEFAULT 0,
    status          VARCHAR(20)  NOT NULL,  -- COMPLETED | COMPLETED_WITH_ERRORS
    error_details   TEXT,                   -- ошибки через \n, NULL если нет ошибок
    imported_at     TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_import_history_user_id ON import_history(user_id);
```

**Зачем каждое поле:**

| Поле | Зачем |
|------|-------|
| `user_id` | Чей импорт. Индексировано для быстрой выборки истории пользователя |
| `filename` | Оригинальное имя файла — полезно для идентификации ("когда я грузил файл от Тинькофф?") |
| `broker` | Зарезервировано для будущего: разные брокеры имеют разные форматы CSV |
| `trades_imported` | Счётчик успешных строк |
| `trades_skipped` | Счётчик пропущенных строк (дубли + ошибки) |
| `status` | `COMPLETED` — всё OK, `COMPLETED_WITH_ERRORS` — часть строк с ошибками |
| `error_details` | Полный список ошибок (текст). `NULL` если ошибок не было |
| `imported_at` | Время импорта |

**Статусы:**
- `COMPLETED` — `errors.isEmpty()` — все строки успешно импортированы (или пропущены как дубликаты без ошибок)
- `COMPLETED_WITH_ERRORS` — есть хотя бы одна строка с ошибкой валидации

> Нет статуса `FAILED` — если файл вообще не читается (не CSV, пустой), бросается исключение до создания записи в `import_history`.

### Поле `source` в таблице `trades`

```sql
-- В таблице trades:
source VARCHAR(20) NOT NULL DEFAULT 'MANUAL'
-- Значения: 'MANUAL' (ручной ввод) | 'CSV_IMPORT' (из файла)
```

**Как отличить импортированные сделки от ручных:**
```sql
-- Только ручные сделки
SELECT * FROM trades WHERE user_id = 1 AND source = 'MANUAL';

-- Только импортированные
SELECT * FROM trades WHERE user_id = 1 AND source = 'CSV_IMPORT';
```

---

## 8. Конфигурация

### Лимит размера файла

```yaml
# application.yml
spring:
  servlet:
    multipart:
      max-file-size: 10MB       # максимальный размер файла
      max-request-size: 10MB    # максимальный размер всего запроса (включая заголовки)
```

**Что происходит при превышении:** Spring возвращает `400 Bad Request` с `MaxUploadSizeExceededException` ещё до вызова контроллера.

**10MB в строках CSV:** ~50,000–100,000 строк (зависит от количества символов в тикерах и ценах). Более чем достаточно для личного финансового трекера.

### Зависимость OpenCSV

```kotlin
// build.gradle.kts
implementation("com.opencsv:opencsv:5.9")
```

**Почему OpenCSV 5.9, а не последняя версия:**
- Стабильная версия с хорошей документацией
- Активно поддерживается
- Не требует Java 17+ API (совместима с Java 21)
- Нет breaking changes в API по сравнению с 4.x

**Альтернативы:**
- **Apache Commons CSV** — чуть проще API, но меньше возможностей для кастомизации
- **Jackson Dataformat CSV** — если уже используется Jackson (он и так есть в Spring Boot), можно маппить в Java объекты через аннотации. Более сложная настройка для динамических заголовков
- **univocity-parsers** — самый быстрый парсер, нужен для очень больших файлов (>100MB). Избыточен для MVP
- **Ручной `split(",")`** — не обрабатывает quoted fields. Строго не рекомендуется

**Почему именно OpenCSV:** Золотая середина между простотой API и функциональностью. Хорошо документирован, много примеров, легко гуглится. Для учебного проекта — оптимальный выбор.

### Профиль test — отключение Kafka

```yaml
# application.yml — профиль test
spring:
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
```

CSV-импорт не использует Kafka напрямую, но Portfolio Service в целом зависит от Kafka. При тестировании CsvImportService Kafka не нужна — это исключение позволяет тестам запускаться без Kafka-брокера.

---

## Итоговая схема взаимодействия компонентов

```
HTTP Client (curl / frontend)
    │
    │ POST /api/v1/portfolio/trades/import
    │ Header: X-User-Id: 1
    │ Body: multipart/form-data, file=@trades.csv
    │
    ▼
API Gateway (8080)
    └── проверяет JWT, добавляет X-User-Id, маршрутизирует → portfolio-service:8082
    │
    ▼
TradeController.importTrades(userId=1, file)
    └── делегирует → CsvImportService.importTrades(1, file)
    │
    ▼
CsvImportService (одна @Transactional транзакция)
    ├── validateFile()
    ├── detectCharset() → UTF-8
    ├── detectSeparator() → ',' или ';'
    ├── OpenCSV: парсинг в строки
    ├── buildColumnIndex() + validateColumns()
    ├── для каждой строки:
    │   ├── parseLine() → Trade
    │   ├── TradeRepository.existsBy...() → дедупликация
    │   ├── getCurrentHoldings() → SELL-проверка
    │   └── TradeRepository.save()
    ├── PortfolioCalculationService.recalculatePosition() × N тикеров
    └── ImportHistoryRepository.save()
    │
    ▼
HTTP Response: 200 OK
    └── { "imported": N, "skipped": M, "duplicates": K, "errors": [...] }
```
