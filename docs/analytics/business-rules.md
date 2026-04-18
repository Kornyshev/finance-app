# Бизнес-правила Finance App

Полный набор бизнес-правил, извлечённых из кода сервисов. Включает формулы расчётов, граничные случаи и условия валидаций.

---

## 1. Портфель (Portfolio Service) <a name="portfolio"></a>

### 1.1. VWAP — Средневзвешенная цена покупки <a name="vwap"></a>

**Формула:**

$$\text{VWAP} = \frac{\sum_{i \in BUY} (\text{price}_i \times \text{quantity}_i)}{\sum_{i \in BUY} \text{quantity}_i}$$

В коде (`PortfolioCalculationService.recalculatePosition()`):

```java
int buyQuantity = 0;
BigDecimal buyTotal = BigDecimal.ZERO;
for (Trade trade : trades) {
    if (trade.getTradeType() == TradeType.BUY) {
        buyQuantity += trade.getQuantity();
        buyTotal = buyTotal.add(
            trade.getPrice().multiply(BigDecimal.valueOf(trade.getQuantity()))
        );
    }
}
BigDecimal averagePrice = buyTotal.divide(
    BigDecimal.valueOf(buyQuantity), 6, RoundingMode.HALF_UP
);
```

**Округление:** до 6 знаков, HALF_UP.

**Важно:** в формуле учитываются ТОЛЬКО BUY-сделки. SELL-сделки не уменьшают `averagePrice` — они только уменьшают `totalQuantity`.

#### Пример расчёта VWAP

| # | Тип | Количество | Цена | Сумма (price × qty) |
|---|-----|------------|------|---------------------|
| 1 | BUY | 100 | 250.50 | 25 050.00 |
| 2 | BUY | 50 | 260.00 | 13 000.00 |
| 3 | SELL | 30 | 270.00 | (не учитывается) |

Расчёт:
- `buyQuantity = 100 + 50 = 150`
- `buyTotal = 25 050 + 13 000 = 38 050`
- `VWAP = 38 050 / 150 = 253.666667` (округлено до 6 знаков)

### 1.2. Текущее количество (Total Quantity)

**Формула:**

$$\text{totalQuantity} = \sum_{i \in BUY} \text{qty}_i - \sum_{i \in SELL} \text{qty}_i$$

```java
int totalQuantity = buyQuantity - sellQuantity;
```

Используя пример выше: `totalQuantity = 150 − 30 = 120`.

### 1.3. Удаление позиции при `totalQuantity ≤ 0`

**Правило:** Если после очередного пересчёта `totalQuantity ≤ 0`, запись из `portfolio_positions` физически удаляется.

```java
if (totalQuantity <= 0) {
    positionRepository.deleteByUserIdAndTicker(userId, ticker);
    return;
}
```

**Почему:** Позиция «закрыта» — все купленные бумаги проданы. История сделок при этом сохраняется (таблица `trades` не очищается).

**Edge case:** Если пользователь снова купит этот тикер — позиция будет создана заново с пересчитанным VWAP по всем оставшимся BUY (включая старые).

### 1.4. Total Invested

**Формула:**

$$\text{totalInvested} = \text{VWAP} \times \text{totalQuantity}$$

```java
BigDecimal totalInvested = averagePrice
    .multiply(BigDecimal.valueOf(totalQuantity))
    .setScale(2, RoundingMode.HALF_UP);
```

Округление: до 2 знаков.

Используя пример: `totalInvested = 253.666667 × 120 = 30 440.00`.

### 1.5. Расчёт P&L (Profit and Loss) <a name="pnl"></a>

Активируется при поступлении котировки из Kafka:

**Формулы:**

$$\text{currentValue} = \text{currentPrice} \times \text{totalQuantity}$$

$$\text{unrealizedPnl} = \text{currentValue} - \text{totalInvested}$$

$$\text{unrealizedPnlPercent} = \frac{\text{unrealizedPnl}}{\text{totalInvested}} \times 100$$

```java
BigDecimal currentValue = price.multiply(BigDecimal.valueOf(position.getTotalQuantity()))
        .setScale(2, RoundingMode.HALF_UP);
position.setCurrentValue(currentValue);

BigDecimal pnl = currentValue.subtract(position.getTotalInvested());
position.setUnrealizedPnl(pnl);

if (position.getTotalInvested().compareTo(BigDecimal.ZERO) != 0) {
    BigDecimal pnlPercent = pnl
        .divide(position.getTotalInvested(), 4, RoundingMode.HALF_UP)
        .multiply(BigDecimal.valueOf(100));
    position.setUnrealizedPnlPercent(pnlPercent);
}
```

**Округления:**
- `currentValue` и `unrealizedPnl` — 2 знака
- `unrealizedPnlPercent` — 4 знака (затем умножается на 100)

**Edge case:** Если `totalInvested = 0` (теоретически невозможно, но защита есть) — `unrealizedPnlPercent` остаётся `null`.

#### Пример P&L

Текущая цена SBER пришла из Kafka: `285.50`.
- `currentValue = 285.50 × 120 = 34 260.00`
- `unrealizedPnl = 34 260.00 − 30 440.00 = +3 820.00` (прибыль)
- `unrealizedPnlPercent = (3 820.00 / 30 440.00) × 100 = 12.5493%`

### 1.6. Валидация SELL — Insufficient Quantity

**Правило:** Нельзя продать больше бумаг, чем есть.

```java
private void validateSellQuantity(Long userId, String ticker, int sellQuantity) {
    List<Trade> trades = tradeRepository.findByUserIdAndTicker(userId, ticker);
    int currentQuantity = trades.stream()
        .mapToInt(t -> t.getTradeType() == TradeType.BUY 
            ? t.getQuantity() 
            : -t.getQuantity())
        .sum();
    
    if (currentQuantity < sellQuantity) {
        throw new InsufficientQuantityException(ticker, currentQuantity, sellQuantity);
    }
}
```

**Когда срабатывает:**
- `POST /trades` с `tradeType=SELL`
- `PUT /trades/{id}` если тип меняется на SELL или количество увеличивается
- В CSV-импорте — для каждой SELL-строки, с учётом «buffer» из BUY-строк этого же импорта

**HTTP-ответ:** 400 Bad Request, `"Недостаточно бумаг SBER: доступно 50, запрошено 100"`.

### 1.7. Дедупликация при CSV-импорте

**Правило:** Сделка считается дубликатом, если в БД уже есть Trade с одинаковыми всеми из этих полей: `userId`, `ticker`, `tradeDate`, `quantity`, `price`.

```java
boolean isDuplicate = tradeRepository
    .existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice(
        userId, ticker, tradeDate, quantity, price
    );
```

**Поведение:** дубликат не вставляется, счётчик `duplicates` инкрементируется, в `errors` ничего не добавляется.

> **НЕ участвуют в дедупликации:** `commission`, `currency`, `instrumentType`, `notes`, `tradeType`. Если у пользователя в один день одна и та же сумма BUY и SELL по одному и тому же тикеру с одинаковой ценой и количеством — вторая будет пропущена. Граничный случай, маловероятный в реальности.

### 1.8. Триггеры пересчёта позиции

`PortfolioCalculationService.recalculatePosition(userId, ticker)` вызывается:

1. **`TradeService.createTrade()`** — после INSERT новой сделки.
2. **`TradeService.updateTrade()`** — после UPDATE; если ticker изменился — пересчёт по обоим тикерам.
3. **`TradeService.deleteTrade()`** — после DELETE.
4. **`CsvImportService.importTrades()`** — в конце импорта, для всех затронутых тикеров.
5. **Kafka quote handler** — НЕ вызывает `recalculatePosition` (структура не меняется), а **только** обновляет цену и P&L в существующей позиции.

### 1.9. Аллокация по типам инструментов

**Формула для каждой группы (по `instrumentType`):**

$$\text{allocationPercent} = \frac{\text{value}_{\text{type}}}{\text{totalValue}} \times 100$$

`value` — сумма `currentValue` по всем позициям этого типа. Если у позиции нет `currentValue` (нет цены) — берётся `totalInvested` как fallback.

**Edge case:** Если `totalValue = 0` — `percent = 0` (без деления на ноль).

### 1.10. Сводка портфеля (Summary)

| Поле | Формула |
|------|---------|
| `totalValue` | `Σ(position.currentValue)` или `null`, если хоть у одной позиции `currentValue == null` |
| `totalInvested` | `Σ(position.totalInvested)` |
| `unrealizedPnl` | `totalValue − totalInvested` или `null` |
| `unrealizedPnlPercent` | `(unrealizedPnl / totalInvested) × 100` или `null` |
| `numberOfPositions` | `count(positions)` |

---

## 2. Планировщик капитала (Planner Service) <a name="planner"></a>

### 2.1. Формула сложного процента (помесячное начисление)

**Базовая формула за один месяц:**

$$C_m = C_{m-1} \times (1 + r_{\text{monthly}}) + S$$

где:
- $C_m$ — капитал на конец месяца $m$
- $C_{m-1}$ — капитал на начало месяца $m$
- $r_{\text{monthly}} = \frac{r_{\text{annual}}}{100 \times 12}$ — месячная ставка из годовой
- $S$ — `monthlySavings` (фиксированная сумма за месяц)

**Порядок операций в месяце:** сначала начисляется доход на текущий капитал, потом добавляется ежемесячный взнос.

**Код (`ProjectionCalculationService`):**

```java
BigDecimal monthlyRate = annualReturn
    .divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP)
    .divide(BigDecimal.valueOf(12), CALC_SCALE, RoundingMode.HALF_UP);

BigDecimal capital = initialCapital;
for (int year = 1; year <= horizonYears; year++) {
    BigDecimal capitalStart = capital;
    BigDecimal yearContributions = BigDecimal.ZERO;
    
    for (int month = 1; month <= 12; month++) {
        BigDecimal investmentReturn = capital.multiply(monthlyRate);
        capital = capital.add(investmentReturn).add(monthlySavings);
        yearContributions = yearContributions.add(monthlySavings);
    }
    
    BigDecimal yearReturn = capital.subtract(capitalStart).subtract(yearContributions);
    yearlyData.add(YearlyDataPoint.builder()
        .year(year)
        .capitalStart(capitalStart.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
        .contributions(yearContributions.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
        .investmentReturn(yearReturn.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
        .capitalEnd(capital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
        .build());
}
```

**Константы:**
- `CALC_SCALE = 10` — точность промежуточных расчётов
- `MONEY_SCALE = 2` — точность итоговых денежных значений

### 2.2. Итоговые показатели

**Total Contributions:**

$$\text{totalContributions} = S \times 12 \times Y$$

где $S$ — `monthlySavings`, $Y$ — `horizonYears`.

**Total Return:**

$$\text{totalReturn} = \text{finalCapital} - \text{initialCapital} - \text{totalContributions}$$

### 2.3. Пошаговый пример (1 000 000 ₽, 50 000 ₽/мес, 10% годовых, 3 года)

**Параметры:** `initialCapital = 1_000_000`, `monthlySavings = 50_000`, `expectedReturn = 10`, `horizonYears = 3`.

**Расчёт `monthlyRate`:**
- $r_{\text{monthly}} = \frac{10}{100 \times 12} = 0.00833\overline{3}$ ≈ `0.0083333333`

**Год 1:**

| Месяц | Capital начало | Доход (× 0.00833) | + Savings | Capital конец |
|-------|----------------|-------------------|-----------|---------------|
| 1 | 1 000 000 | 8 333.33 | 50 000 | 1 058 333.33 |
| 2 | 1 058 333.33 | 8 819.44 | 50 000 | 1 117 152.78 |
| ... | ... | ... | ... | ... |
| 12 | 1 692 706.40 | 14 105.89 | 50 000 | 1 756 812.29 |

(Точные числа зависят от округления промежуточных значений; CALC_SCALE=10.)

**За год 1:**
- `capitalStart = 1 000 000.00`
- `contributions = 50 000 × 12 = 600 000.00`
- `investmentReturn = 1 756 812.29 − 1 000 000 − 600 000 = 156 812.29`
- `capitalEnd ≈ 1 756 812.29`

**Через 3 года:**
- `finalCapital ≈ 3 248 145` (округлённо)
- `totalContributions = 50 000 × 12 × 3 = 1 800 000`
- `totalReturn = 3 248 145 − 1 000 000 − 1 800 000 = 448 145`

> Точные значения вычисляются JS-калькулятором или сервисом — числа выше иллюстративные.

### 2.4. Граничные случаи

| Случай | Параметры | Поведение |
|--------|-----------|-----------|
| Нулевой горизонт | `horizonYears = 0` (только в `/calculate`, в `/params` минимум 1) | `yearlyData = []`, `totalContributions = 0`, `totalReturn = 0`, `finalCapital = initialCapital` |
| Нулевая доходность | `expectedReturn = 0` | `monthlyRate = 0`. Каждый месяц: `capital += monthlySavings`. Результат: линейный рост = `initialCapital + monthlySavings × 12 × Y` |
| Нулевые сбережения | `monthlySavings = 0` | Чистый сложный процент: $C_m = C_{m-1} \times (1 + r_{\text{monthly}})$. Эквивалент: $C_{Y \cdot 12} = C_0 \times (1 + r_m)^{Y \cdot 12}$ |
| Отрицательная доходность | `expectedReturn = -10` | Капитал снижается на 0.83% в месяц от текущего, но `monthlySavings` всё равно прибавляются. Возможен «выход в плюс» если взносы перекрывают убытки |
| Максимум | `expectedReturn = 1000` (10× в год) | Нереалистично, но математически валидно. Капитал растёт на ~83% в месяц. |

### 2.5. Upsert логика для параметров (`PUT /params`)

```java
PlannerParams params = paramsRepository.findByUserId(userId).orElse(null);
if (params == null) {
    params = paramsMapper.toEntity(request, userId);  // INSERT
} else {
    paramsMapper.updateEntity(params, request);        // UPDATE
}
params = paramsRepository.save(params);
```

- На пользователя **не более одной** записи (UNIQUE constraint).
- Поле `created_at` сохраняется при обновлении (не перезаписывается).
- Поле `updated_at` обновляется автоматически (`@UpdateTimestamp`).

### 2.6. Stateless calculate vs stateful projection

| Эндпоинт | Поведение | Назначение |
|----------|-----------|------------|
| `POST /calculate` | Принимает параметры в теле, считает, не сохраняет | Интерактивный пересчёт при движении ползунков на UI |
| `GET /projection` | Берёт сохранённые параметры из БД, считает | «Прогноз для меня» на Dashboard |

---

## 3. Net Worth (Net Worth Service) <a name="net-worth"></a>

### 3.1. Формула чистой стоимости

$$\text{netWorth} = (\text{totalAssets} + \text{portfolioValue}) - \text{totalLiabilities}$$

```java
BigDecimal totalAssets = assets.stream()
    .map(Asset::getValue)
    .reduce(BigDecimal.ZERO, BigDecimal::add);

BigDecimal portfolioValue = fetchPortfolioValue(userId);

BigDecimal totalLiabilities = liabilities.stream()
    .map(Liability::getValue)
    .reduce(BigDecimal.ZERO, BigDecimal::add);

BigDecimal totalAssetsWithPortfolio = totalAssets.add(portfolioValue);
BigDecimal netWorth = totalAssetsWithPortfolio.subtract(totalLiabilities);
```

**Где:**
- `totalAssets` — сумма ручных активов (depo, недвижимость, наличные)
- `portfolioValue` — стоимость инвестиционного портфеля (REST к portfolio-service)
- `totalLiabilities` — сумма обязательств (ипотека, кредиты)

### 3.2. Получение `portfolioValue` через REST

```java
BigDecimal fetchPortfolioValue(Long userId) {
    try {
        PortfolioSummaryResponse summary = portfolioRestClient.get()
            .uri("/api/v1/portfolio/summary")
            .header("X-User-Id", userId.toString())
            .retrieve()
            .body(PortfolioSummaryResponse.class);
        if (summary != null && summary.getTotalValue() != null) {
            return summary.getTotalValue();
        }
    } catch (Exception e) {
        log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
                userId, e.getMessage());
    }
    return BigDecimal.ZERO;
}
```

**Fallback:**
- При сетевом сбое, 4xx/5xx, таймауте → catch → `portfolioValue = 0`.
- Если `summary.totalValue == null` (у пользователя нет позиций или нет цен) → `portfolioValue = 0`.
- В обоих случаях расчёт продолжается без портфеля.

### 3.3. Снэпшоты Net Worth

**Создание (`POST /snapshots`):**
1. Вызвать `calculateNetWorth(userId)` — получить актуальные значения.
2. Создать `NetWorthSnapshot` со всеми полями:
   - `snapshotDate = LocalDate.now()` (только дата)
   - `totalAssets = totalAssetsWithPortfolio` (включая портфель!)
   - `totalLiabilities`
   - `netWorth`
   - `portfolioValue` (отдельно для аналитики)
3. Сохранить.

**Множественные снэпшоты на одну дату:** Разрешены. Уникального constraint нет — пользователь может зафиксировать состояние несколько раз в день.

**Извлечение истории:**
```java
List<NetWorthSnapshot> findByUserIdOrderBySnapshotDateAsc(Long userId);
```
Сортировка по возрастанию даты (для построения графика слева направо).

### 3.4. Edge cases

| Случай | Результат |
|--------|-----------|
| Нет активов | `totalAssets = 0`, `numberOfAssets = 0` |
| Нет обязательств | `totalLiabilities = 0`, `numberOfLiabilities = 0` |
| Нет портфеля | `portfolioValue = 0` |
| Все три равны нулю | `netWorth = 0` |
| Обязательства > активов + портфеля | `netWorth < 0` (валидно — отрицательный собственный капитал) |
| Portfolio service недоступен | `portfolioValue = 0`, расчёт идёт без портфеля; снэпшот сохраняется с `portfolio_value = 0` |

---

## 4. Аутентификация (Auth Service)

### 4.1. Хеширование пароля

**Алгоритм:** BCrypt
**Реализация:** `BCryptPasswordEncoder` (Spring Security)
**Strength:** 10 (по умолчанию) — `2^10 = 1024` итераций
**Длина hash:** 60 символов (формат: `$2a$10$...`)

```java
@Bean PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
}
```

**Хранение:** колонка `password_hash` (VARCHAR(255)) в таблице `users`.

**Проверка:** `passwordEncoder.matches(rawPassword, storedHash)`.

### 4.2. Правила валидации email и пароля

| Поле | Правила | Источник |
|------|---------|----------|
| Email (register/login) | `@NotBlank`, `@Email` (RFC 5322 в реализации Hibernate) | `RegisterRequest`, `LoginRequest` |
| Email (uniqueness) | UNIQUE constraint в БД + проверка `existsByEmail()` | `AuthService.register()` |
| Password (register) | `@NotBlank`, `@Size(min=6, max=100)` | `RegisterRequest` |
| Password (login) | `@NotBlank` (без min/max — old passwords) | `LoginRequest` |

> В MVP **нет** требований сложности пароля (заглавные/цифры/спецсимволы). Только длина 6–100.

### 4.3. JWT — Access Token

| Параметр | Значение |
|----------|----------|
| Алгоритм | HS256 (HMAC-SHA256) |
| Секрет | `${JWT_SECRET}` (минимум 32 символа = 256 бит) |
| Время жизни | **1 час** (`access-expiration: 3600000` мс) |
| Claims | `sub` = userId, `email`, `iat`, `exp` |
| Где хранится | На клиенте в closure (НЕ в localStorage — защита от XSS) |
| Где валидируется | API Gateway (по подписи), без обращения к БД |

### 4.4. JWT — Refresh Token

| Параметр | Значение |
|----------|----------|
| Формат | UUID (`UUID.randomUUID().toString()`) |
| Время жизни | **30 дней** (`refresh-expiration: 2592000000` мс) |
| Хранение в БД | Таблица `refresh_tokens` (id, user_id, token, expires_at, revoked, created_at) |
| Хранение на клиенте | localStorage (более стойкий к перезагрузке вкладки) |

### 4.5. Token Rotation

**Правило:** При каждом успешном `POST /refresh` старый refresh-токен помечается `revoked = true` и выдаётся новый.

```java
public AuthResponse refreshToken(String tokenValue) {
    RefreshToken rt = refreshTokenRepository
        .findByTokenAndRevokedFalse(tokenValue)
        .orElseThrow(() -> new InvalidTokenException("Refresh token невалиден или отозван"));
    
    if (rt.getExpiresAt().isBefore(LocalDateTime.now())) {
        rt.setRevoked(true);
        refreshTokenRepository.save(rt);
        throw new InvalidTokenException("Refresh token просрочен");
    }
    
    rt.setRevoked(true);  // отзываем старый
    refreshTokenRepository.save(rt);
    
    User user = userRepository.findById(rt.getUserId())
        .orElseThrow(() -> new UserNotFoundException(rt.getUserId()));
    
    return generateTokens(user);  // выпускаем новые access + refresh
}
```

**Дополнительно при login:** все ранее выпущенные refresh-токены пользователя отзываются:

```java
@Modifying
@Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.userId = :userId AND rt.revoked = false")
void revokeAllByUserId(Long userId);
```

**Зачем:** Защита от долгоживущих утечек. Если злоумышленник украл refresh-токен — он работает только до следующего legit refresh пользователя.

### 4.6. Защита от enumeration на login

При `InvalidCredentialsException` сообщение всегда `"Неверный email или пароль"` — независимо от того, не существует email или просто пароль не подходит. Защита от перебора email-ов.

---

## 5. Сводная таблица бизнес-правил

| ID | Правило | Сервис | Источник |
|----|---------|--------|----------|
| BR-PORT-1 | VWAP считается только по BUY-сделкам | portfolio | `PortfolioCalculationService` |
| BR-PORT-2 | Округление VWAP до 6 знаков HALF_UP | portfolio | — |
| BR-PORT-3 | totalQuantity = ΣBUY − ΣSELL | portfolio | — |
| BR-PORT-4 | При totalQuantity ≤ 0 позиция удаляется из БД | portfolio | — |
| BR-PORT-5 | totalInvested = VWAP × totalQuantity (2 знака) | portfolio | — |
| BR-PORT-6 | currentValue, unrealizedPnl и т.д. = null пока нет цены | portfolio | — |
| BR-PORT-7 | unrealizedPnlPercent = null если totalInvested = 0 | portfolio | — |
| BR-PORT-8 | SELL валидирует доступное количество | portfolio | `validateSellQuantity` |
| BR-PORT-9 | Пользователь видит только свои сделки/позиции (X-User-Id) | portfolio | контроллеры |
| BR-PORT-10 | Дедупликация CSV по (userId, ticker, tradeDate, quantity, price) | portfolio | `existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice` |
| BR-PORT-11 | CSV: SELL с buffer от BUY в этом же файле | portfolio | `CsvImportService` |
| BR-PORT-12 | Пересчёт позиции триггерится create/update/delete trade и CSV-импорт | portfolio | — |
| BR-PORT-13 | Kafka quote update только обновляет цену, не пересчитывает позицию | portfolio | `MarketDataConsumer.handleQuote` |
| BR-PORT-14 | Сделка может быть MANUAL или CSV_IMPORT | portfolio | enum `TradeSource` |
| BR-PORT-15 | Аллокация: % = value / totalValue × 100; 0 при totalValue=0 | portfolio | — |
| BR-PLAN-1 | Сложный процент с помесячным начислением | planner | `ProjectionCalculationService` |
| BR-PLAN-2 | monthlyRate = expectedReturn / 100 / 12 | planner | — |
| BR-PLAN-3 | Порядок операций в месяце: сначала доход, потом savings | planner | — |
| BR-PLAN-4 | totalContributions = monthlySavings × 12 × horizonYears | planner | — |
| BR-PLAN-5 | totalReturn = finalCapital − initialCapital − totalContributions | planner | — |
| BR-PLAN-6 | На пользователя одна запись параметров (UNIQUE) | planner | UNIQUE constraint |
| BR-PLAN-7 | PUT /params — upsert (создать или обновить) | planner | — |
| BR-PLAN-8 | Валидация: expectedReturn ∈ [−100, 1000], horizonYears ∈ [1, 100] (PUT) | planner | DTO |
| BR-PLAN-9 | /calculate допускает horizonYears=0 (для UI) | planner | DTO |
| BR-NW-1 | netWorth = totalAssets + portfolioValue − totalLiabilities | networth | `NetWorthCalculationService` |
| BR-NW-2 | Fallback: portfolioValue = 0 при недоступности portfolio-service | networth | try/catch в REST-клиенте |
| BR-NW-3 | Снэпшот фиксирует на LocalDate.now() (без времени) | networth | `SnapshotService.createSnapshot` |
| BR-NW-4 | Множественные снэпшоты на одну дату разрешены | networth | нет UNIQUE |
| BR-NW-5 | History отсортирована по snapshot_date ASC | networth | repository query |
| BR-NW-6 | netWorth может быть отрицательным | networth | — |
| BR-AUTH-1 | Пароль хэшируется BCrypt (strength 10) | auth | `BCryptPasswordEncoder` |
| BR-AUTH-2 | Email уникален, проверка `existsByEmail` + UNIQUE constraint | auth | — |
| BR-AUTH-3 | Access-токен JWT HS256, время жизни 1 час | auth | `application.yml` |
| BR-AUTH-4 | Refresh-токен UUID, время жизни 30 дней | auth | — |
| BR-AUTH-5 | Token rotation: на refresh старый отзывается | auth | `AuthService.refreshToken` |
| BR-AUTH-6 | На login отзываются ВСЕ предыдущие refresh-токены | auth | `revokeAllByUserId` |
| BR-AUTH-7 | Сообщение об ошибке login унифицировано (защита от enumeration) | auth | `InvalidCredentialsException` |
| BR-AUTH-8 | На refresh — секрет в JWT должен совпадать у auth и gateway | auth + gateway | shared `JWT_SECRET` |
| BR-AUTH-9 | Пароль: 6–100 символов, без требований сложности | auth | DTO |

---

## 6. Что НЕ реализовано в MVP (известные ограничения)

- **Реализованный P&L** (от закрытых позиций) — не считается. Есть только `unrealized_pnl` для открытых.
- **Cost basis methods (FIFO/LIFO)** — используется только VWAP по BUY. SELL не «уменьшает» средневзвешенную цену.
- **Налоги** — никаких расчётов налогов на прибыль.
- **Дивиденды** — не учитываются ни в P&L, ни в Net Worth.
- **Multi-currency** — все суммы складываются как есть (RUB + USD = RUB+USD без конвертации). Конвертация валют через `currency_rates` пока не реализована.
- **Split (дробление акций)** — не учитываются. Если у бумаги был сплит, надо вручную пересоздать сделки.
- **Автоматические снэпшоты Net Worth** — только ручные через `POST /snapshots`. Нет cron.
- **Уведомления** — нет (например, «целевая стоимость портфеля достигнута»).
- **Соц-функции** — нет (sharing портфеля, друзья).
- **Поиск инструмента по части имени** — только по точному тикеру.
