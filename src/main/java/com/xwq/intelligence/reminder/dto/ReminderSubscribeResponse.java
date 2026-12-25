package com.xwq.intelligence.reminder.dto;

import java.time.Instant;

/**
 * 订阅授权结果。
 */
public record ReminderSubscribeResponse(
    Long id,
    String templateId,
    /** AVAILABLE / CONSUMED */
    String status,
    Instant authorizedAt
) {}
