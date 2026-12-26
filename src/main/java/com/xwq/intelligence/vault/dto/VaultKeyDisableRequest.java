package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.Size;

/**
 * 停用保管箱自定义密钥的请求。
 *
 * <p>必须提供当前密钥：停用要把条目重新加密回服务端主密钥，
 * 没有当前密钥就解不回来。</p>
 *
 * <p>刻意<b>不用</b> {@code @NotBlank}：小程序端把当前密钥放在 {@code X-Vault-Key} 请求头里，
 * 请求体可能整个为空；缺密钥的判定统一交给 service 层（区分「没提供」和「提供错了」）。</p>
 */
public record VaultKeyDisableRequest(
    @Size(max = 256) String currentKey
) {}
