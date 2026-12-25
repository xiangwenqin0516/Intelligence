package com.xwq.intelligence.importfeat.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 粘贴文本导入请求。
 * <p>用户从手机备忘录、邮件、便签等复制内容，一次性粘贴到输入框，提交后解析。</p>
 *
 * @param text 纯文本内容（必填，最大 64KB）
 * @param source 来源标识（可选，例："小米备忘录 2024-01-15"，用于前端展示和来源追溯）
 * @param useLlm 是否允许调用大模型解析（C2：默认 false = 只走本地正则、完全离线；
 *               粘贴内容里常有明文密码，只有用户显式勾选后才会把文本发往 MiniMax）
 */
public record ImportTextRequest(
    @NotNull
    @Size(min = 1, max = 65536, message = "文本长度 1-65536 字符")
    String text,

    @Size(max = 100, message = "来源标识最多 100 字符")
    String source,

    Boolean useLlm
) {
}
