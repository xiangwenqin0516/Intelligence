package com.xwq.intelligence.vault.dto;

import com.xwq.intelligence.vault.VaultApp;

import java.time.Instant;

public record VaultAppDTO(
    Long id,
    String name,
    String description,
    String icon,
    Integer itemCount,
    Instant createdAt,
    Instant updatedAt
) {
    public static VaultAppDTO from(VaultApp a) {
        return new VaultAppDTO(
            a.getId(), a.getName(), a.getDescription(),
            a.getIcon(), a.getItemCount(),
            a.getCreatedAt(), a.getUpdatedAt()
        );
    }
}
