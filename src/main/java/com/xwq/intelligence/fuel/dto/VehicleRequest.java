package com.xwq.intelligence.fuel.dto;

import com.xwq.intelligence.fuel.FuelType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 车辆创建/更新请求。
 */
public record VehicleRequest(
    @NotBlank @Size(max = 64) String name,

    @Size(max = 16) String plateNumber,

    @NotNull FuelType fuelType,

    /** 油箱容量（L），电车可不填 */
    BigDecimal tankCapacityL
) {
}
