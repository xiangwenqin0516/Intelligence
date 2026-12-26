package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 用户修改<b>自己</b>的昵称与用户名。
 *
 * <p>与管理员改别人（{@link UpdateUserRequest}）的区别：这里不接受 role / status，
 * 普通用户改不了自己的角色和启用状态。</p>
 *
 * <p>用户名规则与管理员侧完全一致：全局唯一，且 30 天内只允许改一次。</p>
 */
public record UpdateProfileRequest(
    /**
     * 新用户名。null = 不改。
     * <p>格式在这里校验；唯一性与 30 天冷却由 {@code UserService} 负责（依赖库里已有数据）。</p>
     */
    @Size(min = 3, max = 50)
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "username must be alphanumeric or underscore")
    String username,

    /** 昵称（显示名）。null = 不改；不限次数。 */
    @Size(max = 100) String displayName
) {}
