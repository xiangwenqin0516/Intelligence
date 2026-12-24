package com.xwq.intelligence.plan.dto;

import java.time.LocalDate;

public record MaintenancePlanResponse(
    Long id,
    Long vehicleId,
    String vehicleName,
    String name,
    Integer intervalKm,
    Integer intervalMonths,
    LocalDate lastServiceDate,
    Integer lastServiceOdometer,
    /** 下次保养日期（按时间间隔推算，可空） */
    LocalDate nextDueDate,
    /** 下次保养里程（按里程间隔推算，可空） */
    Integer nextDueOdometer,
    /** 该车当前里程（取加油记录与车辆费用里的最高里程，可空） */
    Integer currentOdometer,
    /** 距下次保养还剩多少公里（可空，负数=已超） */
    Integer kmLeft,
    /** 距下次保养还剩多少天（可空，负数=已超） */
    Long daysLeft,
    /** OVERDUE / SOON / OK */
    String status,
    boolean enabled,
    String note
) {}
