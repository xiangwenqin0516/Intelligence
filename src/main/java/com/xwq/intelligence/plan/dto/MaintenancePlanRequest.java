package com.xwq.intelligence.plan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 保养计划新增/修改请求。
 * <p>intervalKm 与 intervalMonths 至少给一个；lastServiceDate 缺省按今天，lastServiceOdometer 缺省取该车当前里程。</p>
 */
public record MaintenancePlanRequest(
    @NotNull(message = "车辆不能为空") Long vehicleId,
    @NotBlank(message = "名称不能为空") @Size(max = 100) String name,
    Integer intervalKm,
    Integer intervalMonths,
    LocalDate lastServiceDate,
    Integer lastServiceOdometer,
    Boolean enabled,
    @Size(max = 200) String note
) {}
