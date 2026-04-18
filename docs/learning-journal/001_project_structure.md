# 001. Структура монорепозитория

**Дата:** 2026-03-09
**Шаг плана:** Шаг 0.1 — Создание репозитория и базовой структуры
**Время работы агента:** ~10 минут

## Что было сделано

Создана полная структура монорепозитория для микросервисного проекта Finance App:

- **Корневые файлы:** `settings.gradle.kts`, `build.gradle.kts`, `.gitignore`, `README.md`
- **6 микросервисов** в `services/` — каждый со своим `build.gradle.kts`, `Dockerfile`, `application.yml`, пакетной структурой и Application-классом
- **Frontend** — пустая директория с README (Vue.js SPA будет на Фазе 6)
- **Infrastructure** — конфигурации для Nginx, Prometheus, Grafana, Kafka
- **Tests** — директории для E2E, нагрузочных и контрактных тестов
- **Docs** — подпапки для архитектуры, API, гайдов, учебного журнала
- **Gradle Wrapper** — скачаны `gradlew`, `gradle-wrapper.jar` для Gradle 8.12

## Какие технологии и концепции задействованы

- **Gradle Multi-Project Build (Kotlin DSL)** — инструмент сборки для Java-проектов. В монорепозитории позволяет описать все подпроекты (сервисы) в одном месте: `settings.gradle.kts` определяет список подпроектов, а корневой `build.gradle.kts` содержит общие настройки (версия Java, зависимости), чтобы не дублировать их в каждом сервисе. Аналогия из QA: это как shared-конфигурация в тестовом фреймворке — базовые настройки описываются один раз, а каждый модуль наследует и дополняет.

- **Spring Boot 3.x** — фреймворк для создания Java-приложений с минимальной конфигурацией. Каждый сервис — самостоятельное Spring Boot приложение с аннотацией `@SpringBootApplication`. Стартеры (starter-web, starter-data-jpa) подтягивают нужные зависимости автоматически.

- **Gradle Wrapper** — механизм, который позволяет собирать проект без установленного Gradle на машине. Файл `gradlew` скачивает нужную версию Gradle автоматически. Это гарантирует, что все разработчики и CI используют одну и ту же версию.

- **Lombok** — библиотека, генерирующая boilerplate-код (геттеры, сеттеры, конструкторы) через аннотации. Подключена как `compileOnly` + `annotationProcessor`, потому что нужна только при компиляции.

## Архитектурные решения в этом шаге

### 1. `configure(subprojects.filter { it.parent?.name == "services" })` вместо `subprojects {}`

Промежуточный проект `services` (родительская директория) — не сервис, ему не нужен Spring Boot. Фильтрация по `parent?.name == "services"` применяет плагины только к leaf-проектам (конкретным сервисам). Без этого Gradle пытался бы найти `main` класс в пустом проекте `services` и падал.

### 2. Spring Boot plugins `apply false` в корне

```kotlin
id("org.springframework.boot") version "3.4.3" apply false
```

Плагин объявляется в корне (чтобы зафиксировать версию один раз), но не применяется — применяется только в блоке `configure()` для конкретных сервисов.

### 3. `dependencyManagement` в api-gateway

API Gateway использует Spring Cloud Gateway, который управляется через BOM (Bill of Materials) Spring Cloud. BOM — это "список совместимых версий" — гарантирует, что все Spring Cloud библиотеки совместимы между собой.

## Ключевые фрагменты кода с пояснениями

### settings.gradle.kts — определение подпроектов

```kotlin
rootProject.name = "finance-app"

// Каждая строка — отдельный Gradle-подпроект
// Gradle ищет build.gradle.kts по пути services/api-gateway/build.gradle.kts
include(
    "services:api-gateway",
    "services:auth-service",
    "services:portfolio-service",
    "services:planner-service",
    "services:networth-service",
    "services:market-data-service"
)
```

### build.gradle.kts — общие настройки

```kotlin
// Применяем Spring Boot только к сервисам, не к промежуточным проектам
configure(subprojects.filter { it.parent?.name == "services" }) {
    apply(plugin = "java")
    apply(plugin = "org.springframework.boot")
    apply(plugin = "io.spring.dependency-management")

    java {
        // Java 21 — последняя LTS-версия
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Общие зависимости для ВСЕХ сервисов:
    // - actuator: healthcheck и метрики (/actuator/health, /actuator/prometheus)
    // - lombok: генерация boilerplate-кода
    // - spring-boot-starter-test: JUnit 5, Mockito, AssertJ
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-actuator")
        "compileOnly"("org.projectlombok:lombok")
        "annotationProcessor"("org.projectlombok:lombok")
        "testImplementation"("org.springframework.boot:spring-boot-starter-test")
    }
}
```

### Application-класс сервиса (одинаковый паттерн для всех)

```java
package com.financeapp.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// @SpringBootApplication — комбинация трёх аннотаций:
// @Configuration — класс содержит Spring-конфигурацию
// @EnableAutoConfiguration — Spring автоматически настраивает бины по classpath
// @ComponentScan — сканирует текущий пакет и вложенные на наличие @Component, @Service и др.
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        // Точка входа. SpringApplication.run() запускает Spring-контекст,
        // поднимает встроенный веб-сервер (Tomcat/Netty) и начинает обрабатывать запросы
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
```

## Что нового можно узнать (ссылки)

- [Gradle Multi-Project Builds](https://docs.gradle.org/current/userguide/multi_project_builds.html) — официальная документация по multi-project сборкам
- [Spring Boot Getting Started](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html) — структурирование Spring Boot проектов
- [Gradle Kotlin DSL Primer](https://docs.gradle.org/current/userguide/kotlin_dsl.html) — руководство по Kotlin DSL для Gradle

## Возможные проблемы и подводные камни

- **Версии Spring Cloud и Spring Boot должны быть совместимы.** Spring Cloud 2024.0.x работает с Spring Boot 3.4.x. Несовпадение версий — частая причина ClassNotFoundException при старте.
- **Gradle wrapper jar должен быть в Git.** Без `gradle-wrapper.jar` файл `gradlew` не сможет скачать Gradle. В `.gitignore` есть исключение: `!gradle/wrapper/gradle-wrapper.jar`.
- **`build/` директории быстро растут.** Каждый `bootJar` создаёт fat JAR (~30-80 МБ). Не забывать `./gradlew clean` периодически.
- **`application.yml` сервисов указывают на `localhost` порты БД и Kafka.** Для Docker эти адреса будут другими (имена контейнеров). Это решается через Spring-профили (`local` vs `docker`) на Шаге 0.2.

## Связь с предыдущими шагами

Это первый шаг проекта. Структура создана на основе раздела 7 документа архитектуры (`docs/architecture/architecture_overview.md`). Все последующие шаги будут добавлять код внутрь этой структуры.
