package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;

import javax.crypto.SecretKey;

/**
 * 一次请求内的「保管箱密钥上下文」。
 *
 * <p>三种状态：</p>
 * <ul>
 *   <li>{@link #masterMode()}：用户<b>没有</b>启用自定义密钥 —— 条目用服务端主密钥加密，
 *       与改造前完全一致；</li>
 *   <li>{@link #customMode(SecretKey)}：用户启用了自定义密钥，且<b>本次请求带上了正确的密钥</b>
 *       —— 条目用用户密钥加密；</li>
 *   <li>{@link #customModeLocked()}：用户启用了自定义密钥，但本次请求<b>没带</b>或<b>带错了</b>密钥
 *       —— 需要解密的字段一律拒绝（{@link ErrorCode#VAULT_KEY_REQUIRED} / {@link #VAULT_KEY_INVALID}）。</li>
 * </ul>
 *
 * <p>条目自身记录用哪把密钥加密（{@code keyType}），所以读取时按条目标记选密钥，
 * 而不是按「当前用户是否启用了自定义密钥」猜。</p>
 */
public final class VaultKeyContext {

    private final boolean customKeyEnabled;
    private final SecretKey derivedKey;
    private final boolean keyRejected;

    private VaultKeyContext(boolean customKeyEnabled, SecretKey derivedKey, boolean keyRejected) {
        this.customKeyEnabled = customKeyEnabled;
        this.derivedKey = derivedKey;
        this.keyRejected = keyRejected;
    }

    /** 未启用自定义密钥（服务端主密钥模式）。 */
    public static VaultKeyContext masterMode() {
        return new VaultKeyContext(false, null, false);
    }

    /** 已启用自定义密钥，且本次请求带来了正确的密钥。 */
    public static VaultKeyContext customMode(SecretKey derivedKey) {
        if (derivedKey == null) throw new IllegalArgumentException("derivedKey must not be null");
        return new VaultKeyContext(true, derivedKey, false);
    }

    /** 已启用自定义密钥，但本次请求没带来密钥。 */
    public static VaultKeyContext customModeLocked() {
        return new VaultKeyContext(true, null, false);
    }

    /** 已启用自定义密钥，但本次请求带来的密钥是错的。 */
    public static VaultKeyContext customModeRejected() {
        return new VaultKeyContext(true, null, true);
    }

    /** 用户是否启用了自定义密钥。 */
    public boolean isCustomKeyEnabled() {
        return customKeyEnabled;
    }

    /** 本次请求是否带有可用的用户自定义密钥。 */
    public boolean hasCustomKey() {
        return derivedKey != null;
    }

    SecretKey derivedKey() {
        return derivedKey;
    }

    /** 本次请求带来的密钥是否被判定为错误。 */
    public boolean isKeyRejected() {
        return keyRejected;
    }

    /**
     * 取出「本次请求可用的用户密钥」，没有就抛出业务异常。
     * <p>区分两种失败：没带 → 需要提供；带错了 → 密钥不正确。</p>
     */
    SecretKey requireDerivedKey() {
        if (derivedKey != null) return derivedKey;
        if (keyRejected) {
            throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "保管箱密钥不正确");
        }
        throw new BusinessException(ErrorCode.VAULT_KEY_REQUIRED, "请先提供保管箱密钥");
    }

    /** 用用户自定义密钥加密。 */
    String encryptWithUserKey(String plain) {
        return AesGcm.encrypt(requireDerivedKey(), plain);
    }

    /** 用用户自定义密钥解密。 */
    String decryptWithUserKey(String encrypted) {
        try {
            return AesGcm.decrypt(requireDerivedKey(), encrypted);
        } catch (IllegalStateException e) {
            throw new BusinessException(ErrorCode.VAULT_DECRYPT_FAILED,
                "保管箱密钥不正确或数据已损坏");
        }
    }
}
