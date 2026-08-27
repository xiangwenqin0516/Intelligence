package com.xwq.intelligence.user.group.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建/更新用户组请求。
 */
public record UserGroupRequest(
    @NotBlank @Size(max = 50) String name,
    @Size(max = 255) String description
) {}
