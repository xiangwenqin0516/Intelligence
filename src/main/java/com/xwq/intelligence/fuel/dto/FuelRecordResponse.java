package com.xwq.intelligence.fuel.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.xwq.intelligence.fuel.FuelRecord;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 加油记录响应。
 * <p>字段 {@code consumptionLPer100km}（百公里油耗）由服务端基于"本次-上次里程差"计算，
 * 首次记录无历史时为 {@code null}。{@code missingMileage} 标记"里程是否倒退"等异常情况。</p>
 */
@JsonInclude(JsonInclude.Include.ALWAYS)  // 显式 null 也返回（前端要判断）
public record FuelRecordResponse(
    Long id,
    Long vehicleId,
    LocalDate recordDate,
    BigDecimal odometerKm,
    BigDecimal volumeL,
    BigDecimal pricePerL,
    BigDecimal totalCost,
    boolean isFull,
    String station,
    String notes,
    /** 百公里油耗（L/100km 或 kWh/100km），可能为 null */
    BigDecimal consumptionLPer100km,
    Instant createdAt,
    Instant updatedAt
) {
    public static FuelRecordResponse from(FuelRecord r, BigDecimal consumption) {
        return new FuelRecordResponse(
            r.getId(),
            r.getVehicleId(),
            r.getRecordDate(),
            r.getOdometerKm(),
            r.getVolumeL(),
            r.getPricePerL(),
            r.getTotalCost(),
            r.isFull(),
            r.getStation(),
            r.getNotes(),
            consumption,
            r.getCreatedAt(),
            r.getUpdatedAt()
        );
    }
}
