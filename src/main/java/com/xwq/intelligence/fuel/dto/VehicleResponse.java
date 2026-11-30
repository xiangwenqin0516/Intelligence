package com.xwq.intelligence.fuel.dto;

import com.xwq.intelligence.fuel.FuelType;
import com.xwq.intelligence.fuel.Vehicle;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 车辆响应。
 */
public record VehicleResponse(
    Long id,
    String name,
    String plateNumber,
    FuelType fuelType,
    BigDecimal tankCapacityL,
    /** 该车加油记录数（统计用，避免前端再请求一次） */
    long recordCount,
    Instant createdAt,
    Instant updatedAt
) {
    public static VehicleResponse from(Vehicle v, long recordCount) {
        return new VehicleResponse(
            v.getId(),
            v.getName(),
            v.getPlateNumber(),
            v.getFuelType(),
            v.getTankCapacityL(),
            recordCount,
            v.getCreatedAt(),
            v.getUpdatedAt()
        );
    }
}
