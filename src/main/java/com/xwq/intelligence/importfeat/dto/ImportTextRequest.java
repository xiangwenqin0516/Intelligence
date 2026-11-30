package com.xwq.intelligence.importfeat.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 粘贴文本导入请求。
 * <p>用户从手机备忘录、邮件、便签等复制内容，一次性粘贴到输入框，提交后由 LLM/正则解析。</p>
 *
 * @param text 纯文本内容（必填，最大 64KB）
 * @param source 来源标识（可选，例："小米备忘录 2024-01-15"，用于前端展示和来源追溯）
 */
public record ImportTextRequest(
    @NotNull
    @Size(min = 1, max = 65536, message = "文本长度 1-65536 字符")
    String text,

    @Size(max = 100, message = "来源标识最多 100 字符")
    String source
) {
}
