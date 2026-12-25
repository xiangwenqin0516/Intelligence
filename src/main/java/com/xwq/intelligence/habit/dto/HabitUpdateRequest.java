package com.xwq.intelligence.habit.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 修改习惯请求（局部更新：只有非 null 字段才会被写入）。
 */
public record HabitUpdateRequest(
    @Size(min = 1, max = 50, message = "习惯名称长度需在 1..50 之间")
    String name,
    @Size(max = 20, message = "图标最长 20 个字符")
    String icon,
    @Size(max = 20, message = "颜色最长 20 个字符")
    String color,
    @Min(value = 1, message = "目标次数至少为 1")
    @Max(value = 999, message = "目标次数最多为 999")
    Integer targetCount,
    Integer sortOrder,
    /** 归档 / 取消归档 */
    Boolean archived
) {}
