package com.xwq.intelligence.habit.dto;

/**
 * 打卡结果（打卡 / 取消打卡后返回）。
 */
public record HabitCheckinResponse(
    Long habitId,
    /** 打卡日期 */
    String date,
    /** 当天当前累计次数 */
    int count,
    /** 实际生效的模式 ADD / SET */
    String mode
) {}
