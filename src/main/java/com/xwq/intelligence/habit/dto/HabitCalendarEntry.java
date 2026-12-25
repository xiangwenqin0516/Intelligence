package com.xwq.intelligence.habit.dto;

/**
 * 打卡日历的一天（只返回有打卡的日期）。
 */
public record HabitCalendarEntry(
    /** yyyy-MM-dd */
    String date,
    int count
) {}
