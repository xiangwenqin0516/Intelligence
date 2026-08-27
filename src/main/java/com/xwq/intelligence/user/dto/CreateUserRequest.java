package com.xwq.intelligence.user.dto;

import com.xwq.intelligence.user.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 管理员创建用户请求。
 */
public record CreateUserRequest(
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
    String displayName,

    @NotNull
    Role role,

    Integer status
) {}
