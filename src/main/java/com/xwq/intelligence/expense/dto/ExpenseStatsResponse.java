package com.xwq.intelligence.expense.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 跨类别统计。
 */
public record ExpenseStatsResponse(
    String from,
    String to,
    int totalCount,
    BigDecimal totalSpent,
    /** 总加油量（仅 FUEL） */
    BigDecimal totalVolumeL,
    /** 总行驶距离（仅 FUEL，区间内首尾里程差） */
    BigDecimal totalDistanceKm,
    /** 平均百公里油耗（仅 FUEL） */
    BigDecimal avgConsumptionLPer100km,
    /** 按类别聚合 */
    Map<String, ByCategory> byCategory,
    List<MonthlyPoint> monthlyTrend
) {
    public record ByCategory(
        int count,
        /** 该类别的总金额 */
        BigDecimal spent,
        /** 仅 FUEL：加油量（L 或 kWh） */
        BigDecimal amount,
        /** 仅 FUEL：行驶距离（km） */
        BigDecimal distanceKm,
        int recordCount
    ) {}

    public record MonthlyPoint(
        String month,
        BigDecimal totalSpent,
        /** 按类别拆分的金额 */
        Map<String, BigDecimal> byCategory
    ) {}

    public static ExpenseStatsResponse empty() {
        return new ExpenseStatsResponse(null, null, 0, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO, null, Map.of(), List.of());
    }
}
