package com.financeapp.marketdata.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Типобезопасная конфигурация market-data сервиса.
 * Привязана к префиксу market-data в application.yml.
 */
@Data
@Component
@ConfigurationProperties(prefix = "market-data")
public class MarketDataProperties {

    private Moex moex;
    private Cbr cbr;
    private Topics topics;
    private Schedule schedule;
    private List<String> tickers;

    @Data
    public static class Moex {
        private String baseUrl;
    }

    @Data
    public static class Cbr {
        private String url;
    }

    @Data
    public static class Topics {
        private String quotes;
        private String instruments;
        private String currencies;
    }

    @Data
    public static class Schedule {
        private String quotesCron;
        private String instrumentsCron;
        private String currenciesCron;
    }
}
