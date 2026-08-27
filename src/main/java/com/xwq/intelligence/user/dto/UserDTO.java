package com.xwq.intelligence.user.dto;

import com.xwq.intelligence.user.User;

import java.time.Instant;

/**
 * 用户对外 DTO。永远不返回 passwordHash。
 */
public record UserDTO(
    Long id,
    String username,
    String email,
    String displayName,
    String role,
    Integer status,
    Instant createdAt,
    Instant lastLoginAt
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
            u.getLastLoginAt()
        );
    }
}
