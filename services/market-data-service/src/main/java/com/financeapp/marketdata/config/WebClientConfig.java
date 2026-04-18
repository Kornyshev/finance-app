package com.financeapp.marketdata.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Конфигурация WebClient для обращения к внешним API.
 * Отдельные бины для MOEX ISS и ЦБ РФ.
 */
@Configuration
public class WebClientConfig {

    @Bean
    public WebClient moexWebClient(@Value("${market-data.moex.base-url}") String baseUrl) {
        return WebClient.builder()
                .baseUrl(baseUrl)
                .codecs(configurer -> configurer
                        .defaultCodecs()
                        .maxInMemorySize(2 * 1024 * 1024)) // 2 МБ — ответы MOEX могут быть большими
                .build();
    }

    @Bean
    public WebClient cbrWebClient(@Value("${market-data.cbr.url}") String baseUrl) {
        return WebClient.builder()
                .baseUrl(baseUrl)
                .codecs(configurer -> configurer
                        .defaultCodecs()
                        .maxInMemorySize(512 * 1024)) // 512 КБ достаточно для XML ЦБ
                .build();
    }
}
