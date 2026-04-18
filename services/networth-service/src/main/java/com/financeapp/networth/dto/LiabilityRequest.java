package com.financeapp.networth.dto;

import com.financeapp.networth.entity.LiabilityCategory;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * DTO для создания/обновления обязательства.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LiabilityRequest {

    @NotBlank(message = "Название обязательства обязательно")
    @Size(max = 255, message = "Название не должно превышать 255 символов")
    private String name;

    @NotNull(message = "Категория обязательства обязательна")
    private LiabilityCategory category;

    @NotNull(message = "Сумма обязательна")
    @DecimalMin(value = "0", message = "Сумма не может быть отрицательной")
    private BigDecimal value;

    @Size(max = 3, message = "Валюта — код из 3 символов")
    private String currency;

    @Size(max = 500, message = "Заметка не должна превышать 500 символов")
    private String notes;
}
