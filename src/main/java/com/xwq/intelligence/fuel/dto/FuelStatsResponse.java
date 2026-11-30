package com.xwq.intelligence.fuel.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 油耗统计响应。
 *
 * @param from 起始日期
 * @param to 结束日期
 * @param recordCount 记录数
 * @param totalSpent 总花费（元）
 * @param totalVolumeL 总加油量（L 或 kWh）
 * @param totalDistanceKm 总行驶公里数（从里程差累加）
 * @param avgPricePerL 平均单价（元/L 或 元/kWh）
 * @param avgConsumptionLPer100km 平均百公里油耗（按记录加权）
 * @param bestConsumptionLPer100km 最佳（最低）百公里油耗
 * @param worstConsumptionLPer100km 最差（最高）百公里油耗
 * @param monthlyTrend 按月聚合的趋势（升序）
 */
public record FuelStatsResponse(
    String from,
    String to,
    int recordCount,
    BigDecimal totalSpent,
    BigDecimal totalVolumeL,
    BigDecimal totalDistanceKm,
    BigDecimal avgPricePerL,
    BigDecimal avgConsumptionLPer100km,
    BigDecimal bestConsumptionLPer100km,
    BigDecimal worstConsumptionLPer100km,
    List<MonthlyPoint> monthlyTrend
) {
    public record MonthlyPoint(
        /** yyyy-MM */
        String month,
        BigDecimal spent,
        BigDecimal volumeL,
        BigDecimal distanceKm,
        BigDecimal consumptionLPer100km
    ) {}
}
