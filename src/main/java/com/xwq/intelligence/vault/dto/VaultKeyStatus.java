package com.xwq.intelligence.vault.dto;

import java.time.Instant;

/**
 * 保管箱自定义密钥状态。
 *
 * <p>只暴露「有没有启用」和时间戳，<b>绝不回显密钥、盐或校验值</b>。</p>
 *
 * <p>{@code keyValid}：本次请求带来的密钥（{@code X-Vault-Key} 头）是否正确。
 * 未带密钥时为 {@code null}（Jackson 配置 non_null，不序列化该字段），
 * 客户端据此判断「本机保存的密钥还对不对」。</p>
 */
public record VaultKeyStatus(
    boolean enabled,
    Boolean keyValid,
    Instant createdAt,
    Instant updatedAt
) {
}
