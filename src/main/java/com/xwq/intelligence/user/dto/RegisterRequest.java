package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册请求。用户名仅字母数字下划线。
 */
public record RegisterRequest(
    @NotBlank
    @Size(min = 3, max = 50)
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "username must be alphanumeric or underscore")
    String username,

    @NotBlank
    @Size(min = 8, max = 64)
    String password,

    @Email
    String email,

    @Size(max = 100)
    String displayName
) {}
