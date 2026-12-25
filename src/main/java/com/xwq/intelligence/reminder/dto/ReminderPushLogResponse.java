package com.xwq.intelligence.reminder.dto;

import java.time.Instant;
import java.time.LocalDate;

/**
 * 推送记录视图。
 */
public record ReminderPushLogResponse(
    Long id,
    String templateId,
    String sourceType,
    Long sourceId,
    LocalDate remindAt,
    String payload,
    Instant pushedAt
) {}
