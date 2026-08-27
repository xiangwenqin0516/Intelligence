package com.xwq.intelligence.user.dto;

import com.xwq.intelligence.user.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * 管理员更新用户请求。所有字段可选，null 表示不改。
 */
public record UpdateUserRequest(
    @Email String email,
    @Size(max = 100) String displayName,
    Role role,
    Integer status
) {}
