package com.xwq.intelligence.vault.dto;

import java.time.Instant;

/**
 * 保管箱条目 DTO。
 *
 * <p>改造后（引入用户自定义密钥）的语义变化：</p>
 * <ul>
 *   <li>{@code username}：用户名明文。若该条目选择��加密用户名，且本次请求<b>没有</b>带来
 *       正确的保管箱密钥，则为 {@code null}（前端显示 🔒）；</li>
 *   <li>{@code usernameEncrypted}：该条目是否选择��用户名加密（条目级开关）；</li>
 *   <li>{@code locked}：本次请求缺少密钥，导致该条目的敏感字段无法解出；</li>
 *   <li>{@code password}：由 service 层决定明文还是脱敏（"******"）。</li>
 * </ul>
 *
 * <p>{@code hasTotp} 表示该条目是否配置了 TOTP 两步验证密钥（密钥本身永不下发）。</p>
 */
public record VaultItemDTO(
    Long id,
    Long appId,
    String appName,
    String username,
    boolean usernameEncrypted,
    boolean locked,
    String password,
    String url,
    String notes,
    boolean hasTotp,
    Instant createdAt,
    Instant updatedAt
) {
}
