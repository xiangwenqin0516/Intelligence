package com.xwq.intelligence.user.dto;

import com.xwq.intelligence.user.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 管理员更新用户请求。所有字段可选，null 表示不改。
 *
 * <p>{@code username}：登录用户名，<b>全局唯一</b>，且<b>30 天内只允许修改一次</b>。
 * 与当前值相同视为「没改」，既不触发唯一性校验，也不消耗一次改名机会。</p>
 */
public record UpdateUserRequest(
    /**
     * 新用户名。规则与注册保持一致：3-50 字符，仅字母数字下划线。
     * <p>这里只做格式校验；唯一性与改名频率由 {@code UserService} 负责，
     * 因为那两条规则依赖库里已有的数据。</p>
     */
    @Size(min = 3, max = 50)
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "username must be alphanumeric or underscore")
    String username,

    @Email String email,

    /** 昵称（显示名）。不受改名频率限制。 */
    @Size(max = 100) String displayName,

    Role role,
    Integer status
) {}
