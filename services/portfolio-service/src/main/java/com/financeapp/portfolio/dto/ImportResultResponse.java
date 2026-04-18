package com.financeapp.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.util.List;

/**
 * DTO результата импорта сделок из CSV.
 * Содержит количество импортированных/пропущенных строк и список ошибок.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ImportResultResponse {

    private int imported;
    private int skipped;
    private int duplicates;
    private List<String> errors;
}
