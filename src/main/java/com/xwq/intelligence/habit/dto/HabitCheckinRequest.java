package com.xwq.intelligence.habit.dto;

import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 打卡请求。
 * <ul>
 *   <li>{@code mode=ADD}（缺省）：当天已有记录则累加 {@code delta}（缺省 1），没有则插入</li>
 *   <li>{@code mode=SET}：当天已有记录则把次数改成 {@code count}，没有则插入（幂等）</li>
 * </ul>
 * {@code date} 缺省为今天，只允许 [今天-365天, 今天]。
 */
public record HabitCheckinRequest(
    /** ADD / SET，缺省 ADD */
    @Size(max = 10, message = "打卡模式最长 10 个字符")
    String mode,
    /** ADD 模式下的增量，缺省 1 */
    Integer delta,
    /** SET 模式下的目标次数（必填，>= 0） */
    Integer count,
    /** 打卡日期，缺省今天 */
    LocalDate date
) {}
