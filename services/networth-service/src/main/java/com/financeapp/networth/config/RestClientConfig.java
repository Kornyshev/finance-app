package com.financeapp.networth.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Конфигурация RestClient для вызовов к другим микросервисам.
 * RestClient — синхронный HTTP-клиент (Spring 6.1+), рекомендуется для servlet-приложений.
 */
@Configuration
public class RestClientConfig {

    @Bean
    public RestClient portfolioRestClient(
            @Value("${services.portfolio.url}") String portfolioBaseUrl) {
        return RestClient.builder()
                .baseUrl(portfolioBaseUrl)
                .build();
    }
}
