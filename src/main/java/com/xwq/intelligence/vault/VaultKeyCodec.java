package com.xwq.intelligence.vault;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 保管箱自定义密钥的传输编解码。
 *
 * <p>客户端把密钥放在请求头 {@code X-Vault-Key} 里。HTTP 头只能安全承载 ASCII，
 * 而用户自设密钥可能是任意 Unicode，所以约定：<b>请求头的值是密钥 UTF-8 字节的 Base64</b>。
 * 服务端解 Base64 → UTF-8，得到原始密钥。</p>
 *
 * <p>解码失败（不是合法 Base64）时返回 {@code null}，由调用方按「密钥不正确」处理，
 * 而不是当成「没带密钥」——两者给用户的提示不一样。</p>
 */
public final class VaultKeyCodec {

    /** 携带密钥的请求头名。 */
    public static final String HEADER = "X-Vault-Key";

    private VaultKeyCodec() {}

    /** 编码：明文密钥 → 请求头可安全传输的 Base64。 */
    public static String encode(String rawKey) {
        if (rawKey == null || rawKey.isEmpty()) return "";
        return Base64.getEncoder().encodeToString(rawKey.getBytes(StandardCharsets.UTF_8));
    }

    /** 解码：请求头的 Base64 → 明文密钥；无法解码返回 null。 */
    public static String decode(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) return null;
        try {
            byte[] raw = Base64.getDecoder().decode(headerValue.trim());
            return new String(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
