package com.xwq.intelligence.user.dto;

import com.xwq.intelligence.user.User;

import java.time.Instant;

/**
 * 用户对外 DTO。永远不返回 passwordHash。
 *
 * <p>{@code usernameChangedAt}：最近一次修改用户名的时刻。
 * 客户端用它提示「该用户 30 天内已改过用户名，下次可改时间是什么时候」。</p>
 */
public record UserDTO(
    Long id,
    String username,
    String email,
    String displayName,
    String role,
    Integer status,
    Instant createdAt,
    Instant lastLoginAt,
    Instant usernameChangedAt
) {
    public static UserDTO from(User u) {
        return new UserDTO(
            u.getId(),
            u.getUsername(),
            u.getEmail(),
            u.getDisplayName(),
            u.getRole().name(),
            u.getStatus(),
            u.getCreatedAt(),
            u.getLastLoginAt(),
            u.getUsernameChangedAt()
        );
    }
}
