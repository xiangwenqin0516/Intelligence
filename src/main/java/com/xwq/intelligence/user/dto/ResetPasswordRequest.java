package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 管理员重置用户密码请求。
 * <p>与 {@link ChangePasswordRequest} 的区别：不需要旧密码，由 ADMIN 直接覆盖。
 * 长度约束与注册/改密保持一致（8-64）。</p>
 */
public record ResetPasswordRequest(
    @NotBlank
    @Size(min = 8, max = 64)
    String newPassword
) {}
