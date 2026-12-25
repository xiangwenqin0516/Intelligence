package com.xwq.intelligence.reminder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 订阅提醒授权请求（只给模板 id，openid 由服务端取）。
 */
public record ReminderSubscribeRequest(
    @NotBlank(message = "模板 id 不能为空")
    @Size(max = 100, message = "模板 id 最长 100 个字符")
    String templateId
) {}
