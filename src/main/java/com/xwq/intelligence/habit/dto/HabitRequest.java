package com.xwq.intelligence.habit.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新建习惯请求。
 */
public record HabitRequest(
    @NotBlank(message = "习惯名称不能为空")
    @Size(min = 1, max = 50, message = "习惯名称长度需在 1..50 之间")
    String name,
    /** 图标（emoji），缺省 ✅ */
    @Size(max = 20, message = "图标最长 20 个字符")
    String icon,
    /** 主题色，缺省由前端决定 */
    @Size(max = 20, message = "颜色最长 20 个字符")
    String color,
    /** 每日目标次数（1..999），缺省 1 */
    @Min(value = 1, message = "目标次数至少为 1")
    @Max(value = 999, message = "目标次数最多为 999")
    Integer targetCount,
    /** 排序位，缺省 0 */
    Integer sortOrder
) {}
