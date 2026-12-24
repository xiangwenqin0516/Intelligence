package com.xwq.intelligence.plan.dto;

import java.time.Instant;
import java.time.LocalDate;

public record TodoItemResponse(
    Long id,
    String title,
    String note,
    LocalDate dueDate,
    String category,
    String repeatType,
    Integer remindDays,
    boolean done,
    Instant doneAt,
    /** 距离到期天数（负数=已过期） */
    Long daysLeft,
    /** OVERDUE / SOON / OK */
    String status
) {}
