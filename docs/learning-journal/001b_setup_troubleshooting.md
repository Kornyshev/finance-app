# 001b. Troubleshooting при инициализации проекта

**Дата:** 2026-03-09
**Шаг плана:** Шаг 0.1 — Создание репозитория и базовой структуры
**Контекст:** Проблемы, возникшие при настройке Gradle multi-project build, и их решения

---

## Проблема 1: Gradle не установлен на машине

### Что произошло

Команда `gradle wrapper --gradle-version 8.12` завершилась ошибкой:

```
(eval):1: command not found: gradle
```

### Диагностика

Для поиска Gradle были выполнены три команды подряд:

```bash
which gradle          # → "gradle not found"
brew list gradle      # → "Error: No such keg: /opt/homebrew/Cellar/gradle"
sdk list gradle       # → "command not found: sdk"
```

- `which` — ищет исполняемый файл в PATH (стандартных директориях)
- `brew list` — проверяет, установлен ли пакет через Homebrew (пакетный менеджер macOS)
- `sdk list` — проверяет SDKMAN! (менеджер версий для JVM-инструментов)

Ни один из менеджеров не был использован для установки Gradle.

### Почему возникла

Команда `gradle wrapper` — это **курица и яйцо**: чтобы создать Gradle Wrapper, нужен установленный Gradle. Но весь смысл Wrapper в том, чтобы Gradle НЕ нужно было устанавливать.

В реальных проектах Wrapper обычно создаётся один раз (при инициализации проекта) тем, у кого Gradle установлен, а затем коммитится в Git. Все остальные разработчики используют `./gradlew` — скрипт, который сам скачивает нужную версию.

### Как решено

Вместо установки Gradle, файлы Wrapper были скачаны напрямую из GitHub-репозитория Gradle:

```bash
# 1. Создать директорию для wrapper
mkdir -p gradle/wrapper

# 2. Создать файл с версией Gradle
cat > gradle/wrapper/gradle-wrapper.properties << 'EOF'
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.12-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
EOF

# 3. Скачать gradle-wrapper.jar (бинарный загрузчик)
curl -sL "https://raw.githubusercontent.com/gradle/gradle/v8.12.0/gradle/wrapper/gradle-wrapper.jar" \
  -o gradle/wrapper/gradle-wrapper.jar

# 4. Скачать shell-скрипты (Linux/macOS + Windows)
curl -sL "https://raw.githubusercontent.com/gradle/gradle/v8.12.0/gradlew" -o gradlew
curl -sL "https://raw.githubusercontent.com/gradle/gradle/v8.12.0/gradlew.bat" -o gradlew.bat

# 5. Сделать gradlew исполняемым
chmod +x gradlew
```

### Урок

**Gradle Wrapper состоит из 4 файлов**, и все они должны быть в Git:

| Файл | Назначение |
|------|------------|
| `gradlew` | Shell-скрипт для Linux/macOS |
| `gradlew.bat` | Batch-скрипт для Windows |
| `gradle/wrapper/gradle-wrapper.jar` | Java-программа, которая скачивает Gradle |
| `gradle/wrapper/gradle-wrapper.properties` | Версия и URL дистрибутива |

В `.gitignore` важно исключение: `!gradle/wrapper/gradle-wrapper.jar` — без него `.jar` файл будет проигнорирован правилом `*.jar`.

---

## Проблема 2: `bootJar` падает на промежуточном проекте `services`

### Что произошло

Первый запуск `./gradlew build` завершился ошибкой:

```
> Task :services:bootJar FAILED

Execution failed for task ':services:bootJar'.
> Main class name has not been configured and it could not be resolved from classpath
```

Обратите внимание: ошибка на задаче `:services:bootJar` — это проект **директории** `services/`, а не конкретный сервис.

### Почему возникла

Корневой `build.gradle.kts` содержал:

```kotlin
subprojects {
    apply(plugin = "org.springframework.boot")
    // ...
}
```

Блок `subprojects {}` применяется ко **ВСЕМ** подпроектам, включая промежуточные. В Gradle multi-project build структура выглядит так:

```
finance-app (root)
├── services                    ← ЭТО ТОЖЕ ПОДПРОЕКТ!
│   ├── api-gateway             ← leaf-подпроект (сервис)
│   ├── auth-service            ← leaf-подпроект (сервис)
│   └── ...
```

Проект `services` — промежуточный «контейнер». У него нет Java-кода, нет `main`-класса. Но Spring Boot плагин был к нему применён и попытался создать `bootJar` (fat JAR с приложением), для чего ему нужен main-класс.

**Аналогия из QA:** это как если бы тестовый фреймворк пытался запустить тесты из директории `tests/` как тест-кейс, хотя тесты лежат в `tests/unit/`, `tests/e2e/` и т.д.

### Как решено

Заменили `subprojects {}` на фильтрацию по родительскому проекту:

```kotlin
// ДО (неправильно) — применяется ко ВСЕМ подпроектам, включая :services
subprojects {
    apply(plugin = "org.springframework.boot")
}

// ПОСЛЕ (правильно) — только к leaf-проектам внутри services/
configure(subprojects.filter { it.parent?.name == "services" }) {
    apply(plugin = "org.springframework.boot")
}
```

`it.parent?.name == "services"` — проверяет, что родитель подпроекта называется `services`. Это выбирает только:
- `:services:api-gateway` (parent = services) — да
- `:services:auth-service` (parent = services) — да
- `:services` (parent = root project "finance-app") — нет

### Урок

В Gradle `subprojects {}` — опасный блок в монорепозиториях с вложенными директориями. Всегда проверяйте, к каким проектам он применяется. Альтернативы:

1. **`configure()` с фильтром** — как мы сделали
2. **Convention plugins** (Gradle лучшая практика) — создать `buildSrc/` с плагином `spring-boot-service` и применять его явно в каждом `build.gradle.kts`
3. **Проверка наличия src/** — `subprojects.filter { file("${it.projectDir}/src").exists() }`

---

## Проблема 3: `bootJar` падает на реальных сервисах — нет main-класса

### Что произошло

После исправления проблемы 2, `./gradlew build` снова упал:

```
> Task :services:api-gateway:bootJar FAILED

Main class name has not been configured and it could not be resolved
from classpath .../services/api-gateway/build/resources/main
```

Теперь ошибка на **конкретном сервисе** `:services:api-gateway`.

### Почему возникла

Spring Boot плагин при создании `bootJar` ищет класс с `public static void main(String[])`. У сервисов были:
- `application.yml` — есть (в `src/main/resources`)
- `build.gradle.kts` — есть
- Java-код — **отсутствует**

Gradle скомпилировал пустой проект, поместил `application.yml` в `build/resources/main`, но Java-классов в `build/classes` не оказалось. Spring Boot плагин не нашёл main-класс.

**Аналогия из QA:** это как настроить тестовый runner с конфигурацией (timeout, retries, baseUrl), но не добавить ни одного тест-кейса. Runner запустится, но упадёт, потому что нечего выполнять.

### Как решено

Создан минимальный Application-класс для каждого сервиса:

```java
package com.financeapp.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ApiGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
```

Это минимальный рабочий Spring Boot application — запускается, поднимает контекст, слушает порт. Пока не делает ничего полезного, но Gradle может его скомпилировать и упаковать.

### Урок

Spring Boot проект не может существовать без main-класса. Если вы инициализируете скелет проекта, **всегда** создавайте Application-класс сразу, даже если сервис ещё пустой. Это "точка входа" — без неё:

- `./gradlew build` падает
- `./gradlew bootRun` падает
- Docker build падает (при создании JAR)

---

## Сводная таблица проблем

| # | Ошибка | Причина | Решение | Время на fix |
|---|--------|---------|---------|-------------|
| 1 | `command not found: gradle` | Gradle не установлен на машине | Скачать wrapper-файлы вручную через `curl` | ~2 мин |
| 2 | `:services:bootJar FAILED` | `subprojects {}` применил Spring Boot к промежуточному проекту | Фильтрация: `subprojects.filter { it.parent?.name == "services" }` | ~3 мин |
| 3 | `:services:api-gateway:bootJar FAILED` | Нет Java-кода → нет main-класса | Создать placeholder Application-классы для всех сервисов | ~2 мин |

---

## Общие уроки для настройки dev-окружения

### 1. Gradle Wrapper — обязательно в репозитории
Не полагайтесь на локально установленный Gradle. Wrapper гарантирует, что все разработчики и CI/CD используют одну версию. При новом проекте первое, что нужно — создать Wrapper и закоммитить.

### 2. Сначала `build`, потом всё остальное
После любого изменения в структуре Gradle — сразу `./gradlew build`. Не откладывайте проверку. Чем дальше от изменения — тем сложнее найти причину ошибки.

### 3. Читайте путь задачи в ошибке
Gradle указывает **полный путь** задачи, которая упала:
- `:services:bootJar` — проблема в промежуточном проекте `services`
- `:services:api-gateway:bootJar` — проблема в конкретном сервисе

Путь задачи — первая подсказка для диагностики.

### 4. `subprojects {}` — с осторожностью
В монорепозитории с вложенной структурой (`services/auth-service/`) `subprojects {}` в корневом `build.gradle.kts` захватывает промежуточные проекты-директории. Используйте `configure()` с фильтром или convention plugins.

### 5. Spring Boot проект = main-класс
Даже пустой Spring Boot сервис нуждается в классе с `@SpringBootApplication` и `main()`. Без этого Gradle не может создать исполняемый JAR.
