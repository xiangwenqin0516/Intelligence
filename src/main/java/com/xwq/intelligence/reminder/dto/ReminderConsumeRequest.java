package com.xwq.intelligence.reminder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 核销提醒授权请求。
 */
public record ReminderConsumeRequest(
    @NotBlank(message = "模板 id 不能为空")
    @Size(max = 100, message = "模板 id 最长 100 个字符")
    String templateId
) {}
