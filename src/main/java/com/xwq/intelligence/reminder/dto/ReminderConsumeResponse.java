package com.xwq.intelligence.reminder.dto;

/**
 * 核销结果。
 *
 * @param consumed 是否真的核销掉一条（没有可用授权时为 false，不报错）
 */
public record ReminderConsumeResponse(
    boolean consumed,
    String templateId
) {}
