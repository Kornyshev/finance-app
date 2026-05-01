package com.financeapp.portfolio.config;

import com.financeapp.portfolio.kafka.QuoteMessage;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Конфигурация Kafka Consumer для портфельного сервиса.
 * <p>
 * Содержит две независимые фабрики:
 * <ol>
 *   <li>{@code kafkaListenerContainerFactory} — общая фабрика для топиков
 *       {@code market-data.instruments} и {@code market-data.currencies}.
 *       Использует JsonDeserializer с trusted packages и читает FQN целевого
 *       класса из заголовка {@code __TypeId__}. Поведение унаследовано от MVP.</li>
 *   <li>{@code quotesListenerContainerFactory} — отдельная фабрика только для
 *       топика {@code market-data.quotes}. Игнорирует {@code __TypeId__}
 *       и десериализует тело сообщения в локальный
 *       {@link com.financeapp.portfolio.kafka.QuoteMessage}, чтобы разорвать
 *       связку по FQN-классу с продьюсером (market-data-service).</li>
 * </ol>
 */
@Configuration
public class KafkaConsumerConfig {

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    @Value("${spring.kafka.consumer.group-id:portfolio-service}")
    private String groupId;

    /**
     * Базовые свойства, общие для обеих фабрик: bootstrap-servers, group-id,
     * auto-offset-reset, ErrorHandlingDeserializer-обёртки и JsonDeserializer
     * как фактический value-десериализатор.
     */
    private Map<String, Object> baseProps() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        // ErrorHandlingDeserializer оборачивает настоящий десериализатор:
        // если сообщение не парсится — ошибка логируется, а не ломает весь consumer
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JsonDeserializer.class);
        return props;
    }

    /**
     * Общая ConsumerFactory для топиков instruments и currencies.
     * Сохраняет прежнее поведение: читает FQN из заголовка {@code __TypeId__}
     * и резолвит класс через trusted packages.
     */
    @Bean
    public ConsumerFactory<String, Object> consumerFactory() {
        Map<String, Object> props = baseProps();

        // Разрешаем десериализацию классов из наших пакетов
        props.put(JsonDeserializer.TRUSTED_PACKAGES,
                "com.financeapp.portfolio.kafka,com.financeapp.marketdata.dto");

        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> kafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory());
        return factory;
    }

    /**
     * Отдельная ConsumerFactory именно для топика {@code market-data.quotes}.
     * <p>
     * Зачем нужна отдельная фабрика:
     * <ul>
     *   <li>Продьюсер в market-data-service записывает FQN своего класса
     *       {@code com.financeapp.marketdata.dto.QuoteMessage} в заголовок
     *       {@code __TypeId__}. Этот класс физически отсутствует в classpath
     *       portfolio-service, поэтому стандартный JsonDeserializer падает
     *       с {@link ClassNotFoundException}.</li>
     *   <li>{@code USE_TYPE_INFO_HEADERS=false} говорит десериализатору:
     *       «не смотри в заголовки, всегда десериализуй в указанный default
     *       тип». Целевой тип задан через {@code VALUE_DEFAULT_TYPE} —
     *       локальный {@link QuoteMessage} portfolio-service.</li>
     *   <li>{@code TRUSTED_PACKAGES} здесь намеренно не указан: при
     *       USE_TYPE_INFO_HEADERS=false он не используется (нечего
     *       резолвить из заголовков).</li>
     * </ul>
     * Это разрывает связку по FQN-классу между сервисами: контракт между
     * ними — структура JSON, а не имя Java-класса.
     */
    @Bean
    public ConsumerFactory<String, QuoteMessage> quotesConsumerFactory() {
        Map<String, Object> props = baseProps();

        // Игнорировать __TypeId__ из заголовков и всегда использовать локальный DTO
        props.put(JsonDeserializer.USE_TYPE_INFO_HEADERS, false);
        props.put(JsonDeserializer.VALUE_DEFAULT_TYPE,
                "com.financeapp.portfolio.kafka.QuoteMessage");

        return new DefaultKafkaConsumerFactory<>(props);
    }

    /**
     * ContainerFactory для листенера котировок. Привязан к
     * {@link #quotesConsumerFactory()}.
     * Используется в {@code @KafkaListener(containerFactory =
     * "quotesListenerContainerFactory")}.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, QuoteMessage> quotesListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, QuoteMessage> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(quotesConsumerFactory());
        return factory;
    }
}
