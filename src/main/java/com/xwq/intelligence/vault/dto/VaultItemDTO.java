package com.xwq.intelligence.vault.dto;

import com.xwq.intelligence.vault.VaultItem;

import java.time.Instant;

/**
 * 保管箱条目 DTO。
 * <p>password 字段由 service 层决定明文还是脱敏（"******"）。</p>
 */
public record VaultItemDTO(
    Long id,
    Long appId,
    String appName,
    String username,
    String password,
    String url,
    String notes,
    Instant createdAt,
    Instant updatedAt
) {
    /** password 字段填充脱敏占位 */
    public static VaultItemDTO masked(VaultItem item, String appName) {
        return new VaultItemDTO(
            item.getId(), item.getAppId(), appName,
            item.getUsername(), "******",
            item.getUrl(), item.getNotes(),
            item.getCreatedAt(), item.getUpdatedAt()
        );
    }

    /** password 字段填充明文（仅 reveal 接口用） */
    public static VaultItemDTO revealed(VaultItem item, String appName) {
        return new VaultItemDTO(
            item.getId(), item.getAppId(), appName,
            item.getUsername(), item.getPassword(),
            item.getUrl(), item.getNotes(),
            item.getCreatedAt(), item.getUpdatedAt()
        );
    }
}
