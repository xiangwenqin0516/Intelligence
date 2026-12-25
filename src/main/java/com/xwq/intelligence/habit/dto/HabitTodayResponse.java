package com.xwq.intelligence.habit.dto;

/**
 * 首页打卡卡片用的精简习惯视图（只含未归档习惯）。
 */
public record HabitTodayResponse(
    Long id,
    String name,
    String icon,
    String color,
    int targetCount,
    /** 今日已打卡次数 */
    int todayCount,
    /** 连续完成天数 */
    int streak
) {}
