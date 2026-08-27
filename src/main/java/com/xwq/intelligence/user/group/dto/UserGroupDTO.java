package com.xwq.intelligence.user.group.dto;

import com.xwq.intelligence.user.User;
import com.xwq.intelligence.user.group.UserGroup;

import java.time.Instant;
import java.util.List;

public record UserGroupDTO(
    Long id,
    String name,
    String description,
    Instant createdAt,
    Instant updatedAt,
    List<Long> memberIds
) {
    public static UserGroupDTO from(UserGroup g, List<Long> memberIds) {
        return new UserGroupDTO(
            g.getId(), g.getName(), g.getDescription(),
            g.getCreatedAt(), g.getUpdatedAt(),
            memberIds
        );
    }
}
