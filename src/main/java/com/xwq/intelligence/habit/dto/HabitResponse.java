package com.xwq.intelligence.habit.dto;

import java.time.Instant;

/**
 * 习惯详情（含今日次数、连续天数、最近 30 天完成率）。
 */
public record HabitResponse(
    Long id,
    String name,
    String icon,
    String color,
    int targetCount,
    int sortOrder,
    boolean archived,
    /** 今日已打卡次数 */
    int todayCount,
    /** 连续完成天数（今天没打卡时从昨天起算） */
    int streak,
    /** 最近 30 天完成率（0..1，保留 4 位小数） */
    double completionRate,
    Instant createdAt,
    Instant updatedAt
) {}
