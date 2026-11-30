package com.xwq.intelligence.expense.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/**
 * 费用响应。
 *
 * @param fuelConsumptionLPer100km 百公里油耗（仅 FUEL 类别，可能 null）
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ExpenseResponse(
    Long id,
    Long vehicleId,
    String categoryCode,
    LocalDate occurredAt,
    BigDecimal amount,
    Integer odometerKm,
    String description,
    String notes,
    Map<String, Object> meta,
    BigDecimal fuelConsumptionLPer100km,
    Instant createdAt,
    Instant updatedAt
) {}
