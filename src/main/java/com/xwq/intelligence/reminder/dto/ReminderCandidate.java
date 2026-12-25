package com.xwq.intelligence.reminder.dto;

import java.time.LocalDate;

/**
 * 一条可推送的提醒候选。
 *
 * @param source    来源类型（TODO / BILL / SUBSCRIPTION / DOCUMENT ...）
 * @param sourceId  来源实体 id
 * @param priority  0=已逾期，1=今天到期，2=7 天内到期
 */
public record ReminderCandidate(
    String source,
    Long sourceId,
    String title,
    String subtitle,
    LocalDate dueDate,
    Long daysLeft,
    /** OVERDUE / SOON / OK */
    String status,
    String category,
    int priority
) {}
