package com.xwq.intelligence.fuel.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 加油/充电记录请求。
 */
public record FuelRecordRequest(
    @NotNull LocalDate recordDate,

    @NotNull
    @DecimalMin(value = "0.0", inclusive = false, message = "里程数必须大于 0")
    BigDecimal odometerKm,

    @NotNull
    @DecimalMin(value = "0.0", inclusive = false, message = "加油量必须大于 0")
    BigDecimal volumeL,

    @NotNull
    @DecimalMin(value = "0.0", inclusive = false, message = "单价必须大于 0")
    BigDecimal pricePerL,

    /** 总价（= volumeL × pricePerL），可不填，服务端自动算 */
    BigDecimal totalCost,

    Boolean isFull,

    @Size(max = 64) String station,

    @Size(max = 500) String notes
) {
}
