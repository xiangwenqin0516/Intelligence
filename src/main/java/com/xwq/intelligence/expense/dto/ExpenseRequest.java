package com.xwq.intelligence.expense.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * 费用新增/修改请求。
 * <p>{@code meta} 是类别扩展字段，key 对应 metaSchema.fields[].key。</p>
 */
public record ExpenseRequest(
    @NotBlank String categoryCode,

    @NotNull LocalDate occurredAt,

    @NotNull
    @DecimalMin(value = "0.0", inclusive = false, message = "金额必须大于 0")
    BigDecimal amount,

    Integer odometerKm,

    String description,

    String notes,

    Map<String, Object> meta
) {}
