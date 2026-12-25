package com.xwq.intelligence.reminder.dto;

import java.util.List;

/**
 * 推送候选列表。
 *
 * @param count             候选条数
 * @param hasAvailableQuota 是否还有可用订阅授权
 */
public record ReminderPushCandidatesResponse(
    int count,
    boolean hasAvailableQuota,
    List<ReminderCandidate> candidates
) {}
