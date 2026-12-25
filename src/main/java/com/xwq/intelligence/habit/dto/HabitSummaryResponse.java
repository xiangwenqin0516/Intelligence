package com.xwq.intelligence.habit.dto;

import java.util.List;

/**
 * 打卡汇总（首页 / 统计页）。
 */
public record HabitSummaryResponse(
    /** 今日需打卡的习惯数（未归档） */
    int todayTotal,
    /** 今日已完成目标的习惯数（未归档） */
    int todayDone,
    List<Item> items
) {

    public record Item(
        Long habitId,
        String name,
        String icon,
        /** 连续完成天数 */
        int streak,
        /** 最近 30 天完成率（0..1，保留 4 位小数） */
        double completionRate,
        int targetCount,
        /** 今日已打卡次数 */
        int todayCount
    ) {}
}
