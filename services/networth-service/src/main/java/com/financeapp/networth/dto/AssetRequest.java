package com.financeapp.networth.dto;

import com.financeapp.networth.entity.AssetCategory;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * DTO для создания/обновления актива.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AssetRequest {

    @NotBlank(message = "Название актива обязательно")
    @Size(max = 255, message = "Название не должно превышать 255 символов")
    private String name;

    @NotNull(message = "Категория актива обязательна")
    private AssetCategory category;

    @NotNull(message = "Стоимость обязательна")
    @DecimalMin(value = "0", message = "Стоимость не может быть отрицательной")
    private BigDecimal value;

    @Size(max = 3, message = "Валюта — код из 3 символов")
    private String currency;

    @Size(max = 500, message = "Заметка не должна превышать 500 символов")
    private String notes;
}
