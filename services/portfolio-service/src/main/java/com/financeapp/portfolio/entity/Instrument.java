package com.financeapp.portfolio.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Метаданные инструмента — справочная информация, получаемая из Kafka-топика market-data.instruments.
 * Тикер уникален. Обновляется при каждом новом сообщении из Market Data Service.
 */
@Entity
@Table(name = "instruments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Instrument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String ticker;

    @Column(name = "short_name", length = 100)
    private String shortName;

    @Column(name = "full_name", length = 255)
    private String fullName;

    @Column(name = "instrument_type", length = 20)
    private String instrumentType;

    @Column(length = 10)
    private String board;

    @Column(length = 3)
    private String currency;

    @Column(name = "lot_size")
    private Integer lotSize;

    @Column(name = "face_value", precision = 18, scale = 6)
    private BigDecimal faceValue;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
