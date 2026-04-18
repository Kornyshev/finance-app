package com.financeapp.portfolio.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * История импорта сделок из CSV-файлов.
 * Используется для отслеживания статуса и результатов импорта.
 */
@Entity
@Table(name = "import_history")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ImportHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String filename;

    @Column(length = 100)
    private String broker;

    @Column(name = "trades_imported")
    @Builder.Default
    private Integer tradesImported = 0;

    @Column(name = "trades_skipped")
    @Builder.Default
    private Integer tradesSkipped = 0;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "error_details", columnDefinition = "text")
    private String errorDetails;

    @Column(name = "imported_at")
    private LocalDateTime importedAt;
}
