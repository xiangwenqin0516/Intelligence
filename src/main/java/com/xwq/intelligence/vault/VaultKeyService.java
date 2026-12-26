package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 保管箱「用户自定义密钥」服务。
 *
 * <h3>威胁模型</h3>
 * <p>服务端<b>不保存密钥本身</b>，只保存三样东西：随机盐、PBKDF2 迭代次数、
 * 一个用派生密钥加密的固定常量（{@code keyCheck}）。客户端在每个保管箱请求上通过
 * {@code X-Vault-Key} 请求头带上自己的密钥，服务端用盐派生后解密 {@code keyCheck}
 * 校验是否正确。</p>
 * <p>因此：<b>整库被拖走也无法解密任何条目</b>——服务端主密钥不在库里，
 * 攻击者还必须再拿到用户手里的密钥。</p>
 *
 * <h3>派生与缓存</h3>
 * <p>PBKDF2-HMAC-SHA256，迭代次数由 {@code app.vault.key-iterations} 配置（默认 210000）。
 * 派生一次约 100~200ms，故派生结果缓存在<b>进程内存</b>里（TTL 30 分钟，
 * 以 SHA-256(用户密钥) 为索引）——只驻留内存，不落库、不落盘、不写日志。</p>
 *
 * <h3>启用/停用时的重新加密</h3>
 * <p>启用自定义密钥会把该用户<b>所有</b>条目从服务端主密钥重新加密为用户密钥；
 * 停用则反向重加密回主密钥。条目用 {@code keyType} 列记录自己是用哪把密钥加密的，
 * 所以中途失败也不会让整批数据报废（重加密在同一个事务里，失败即回滚）。</p>
 */
@Service
public class VaultKeyService {

    /** 用于校验密钥正确性的固定明文常量。 */
    private static final String KEY_CHECK_PLAINTEXT = "TREASURE-VAULT-KEY-CHECK-V1";

    private static final int SALT_LENGTH = 16;
    private static final int KEY_LENGTH_BITS = 256;

    /** 派生密钥在内存中的缓存 TTL（毫秒）。 */
    private static final long CACHE_TTL_MS = 30 * 60 * 1000L;

    private final VaultUserKeyRepository userKeyRepository;
    private final VaultItemRepository itemRepository;
    private final CryptoService cryptoService;

    @Value("${app.vault.key-iterations:210000}")
    private int iterations;

    /** 内存缓存：userId → (密钥指纹, 派生密钥, 过期时间) */
    private final Map<Long, CachedKey> derivedKeyCache = new ConcurrentHashMap<>();

    public VaultKeyService(VaultUserKeyRepository userKeyRepository,
                           VaultItemRepository itemRepository,
                           CryptoService cryptoService) {
        this.userKeyRepository = userKeyRepository;
        this.itemRepository = itemRepository;
        this.cryptoService = cryptoService;
    }

    // ==================== 状态 ====================

    /** 该用户是否已启用自定义密钥。 */
    @Transactional(readOnly = true)
    public boolean isEnabled(Long userId) {
        return userKeyRepository.existsByUserId(userId);
    }

    /**
     * 自定义密钥状态（只回显「有没有启用」和时间戳，绝不回显密钥/盐/校验值）。
     */
    @Transactional(readOnly = true)
    public com.xwq.intelligence.vault.dto.VaultKeyStatus status(Long userId) {
        return status(userId, null);
    }

    /**
     * 自定义密钥状态 + 本次请求带来的密钥是否正确。
     *
     * @param rawKey 本次请求头里带过来的密钥（明文）；没带时传 null
     */
    @Transactional(readOnly = true)
    public com.xwq.intelligence.vault.dto.VaultKeyStatus status(Long userId, String rawKey) {
        return userKeyRepository.findByUserId(userId)
            .map(k -> new com.xwq.intelligence.vault.dto.VaultKeyStatus(
                true,
                rawKey == null || rawKey.isBlank() ? null : verify(userId, rawKey),
                k.getCreatedAt(), k.getUpdatedAt()))
            .orElseGet(() -> new com.xwq.intelligence.vault.dto.VaultKeyStatus(false, null, null, null));
    }

    /**
     * 校验客户端提供的密钥是否正确（不修改任何数据）。
     *
     * <p>走 {@link #derive}，命中内存缓存时几乎不耗 CPU；密钥不对时不会写缓存。</p>
     */
    @Transactional(readOnly = true)
    public boolean verify(Long userId, String rawKey) {
        Optional<VaultUserKey> config = userKeyRepository.findByUserId(userId);
        if (config.isEmpty()) return false;
        if (rawKey == null || rawKey.isBlank()) return false;
        try {
            derive(config.get(), rawKey);
            return true;
        } catch (BusinessException e) {
            return false;
        }
    }

    /**
     * 解析本次请求的密钥上下文。
     * <ul>
     *   <li>用户未启用自定义密钥 → {@link VaultKeyContext#masterMode()}；</li>
     *   <li>已启用但请求没带密钥 → {@link VaultKeyContext#customModeLocked()}；</li>
     *   <li>已启用且密钥正确 → {@link VaultKeyContext#customMode(SecretKey)}；</li>
     *   <li>已启用且密钥错误 → {@link VaultKeyContext#customModeRejected()}。</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public VaultKeyContext context(Long userId, String rawKey) {
        Optional<VaultUserKey> config = userKeyRepository.findByUserId(userId);
        if (config.isEmpty()) return VaultKeyContext.masterMode();
        if (rawKey == null || rawKey.isBlank()) return VaultKeyContext.customModeLocked();
        try {
            SecretKey derived = derive(config.get(), rawKey);
            return VaultKeyContext.customMode(derived);
        } catch (BusinessException e) {
            return VaultKeyContext.customModeRejected();
        }
    }

    /**
     * 从请求头 {@code X-Vault-Key} 解析密钥上下文。
     * <p>头里的值是密钥 UTF-8 字节的 Base64（HTTP 头只能安全承载 ASCII）。
     * 头存在但解不出合法 Base64 → 视为「密钥不正确」，而不是「没带密钥」——
     * 两者的用户提示不一样。</p>
     */
    @Transactional(readOnly = true)
    public VaultKeyContext contextFromHeader(Long userId, String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return context(userId, null);
        }
        String decoded = VaultKeyCodec.decode(headerValue);
        if (decoded == null) {
            // 带了但解不开：当成错误密钥
            return userKeyRepository.existsByUserId(userId)
                ? VaultKeyContext.customModeRejected()
                : VaultKeyContext.masterMode();
        }
        return context(userId, decoded);
    }

    // ==================== 启用 / 停用 / 更换 ====================

    /**
     * 启用自定义密钥，并把该用户全部条目重新加密为用户密钥。
     * <p>若此前已启用，则视为<b>更换密钥</b>：必须提供正确的当前密钥
     * （{@code currentKey}），否则拒绝——否则旧数据会被永久锁死。</p>
     *
     * @param encryptUsernames 是否把所有条目的用户名也一并加密。
     *                          为 true 时，原本明文存储的用户名会被加密并标记为「已加密」；
     *                          为 false 时保持各条目原有的加密状态。
     */
    @Transactional
    public void enable(Long userId, String newKey, String currentKey, boolean encryptUsernames) {
        if (newKey == null || newKey.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请输入保管箱密钥");
        }
        if (newKey.length() < 8) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "保管箱密钥至少 8 个字符");
        }
        Optional<VaultUserKey> existing = userKeyRepository.findByUserId(userId);

        // 旧的用户密钥（仅在「更换密钥」时需要）：用于解开存量条目
        SecretKey sourceUserKey = null;
        if (existing.isPresent()) {
            if (currentKey == null || currentKey.isBlank()) {
                throw new BusinessException(ErrorCode.VAULT_KEY_REQUIRED, "更换密钥必须提供当前保管箱密钥");
            }
            if (!verify(userId, currentKey)) {
                throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "当前保管箱密钥不正确");
            }
            sourceUserKey = deriveKey(currentKey, existing.get().getSalt(), existing.get().getIterations());
        }

        byte[] salt = new byte[SALT_LENGTH];
        new SecureRandom().nextBytes(salt);
        String saltB64 = Base64.getEncoder().encodeToString(salt);
        SecretKey targetUserKey = deriveKey(newKey, saltB64, iterations);
        String keyCheck = AesGcm.encrypt(targetUserKey, KEY_CHECK_PLAINTEXT);

        // 先重加密条目，再落配置：任一步失败都回滚，不会出现「配置已改、数据没改」
        reencryptAll(userId, sourceUserKey, targetUserKey, encryptUsernames);

        VaultUserKey config = existing.orElseGet(() -> VaultUserKey.builder().userId(userId).build());
        config.setUserId(userId);
        config.setSalt(saltB64);
        config.setIterations(iterations);
        config.setKeyCheck(keyCheck);
        userKeyRepository.save(config);
        derivedKeyCache.remove(userId);
    }

    /**
     * 停用自定义密钥：把该用户全部条目重新加密回服务端主密钥。
     * <p>必须提供正确的当前密钥——没有它就无法把条目解回来。</p>
     */
    @Transactional
    public void disable(Long userId, String currentKey) {
        Optional<VaultUserKey> config = userKeyRepository.findByUserId(userId);
        if (config.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "尚未启用自定义密钥");
        }
        if (currentKey == null || currentKey.isBlank()) {
            throw new BusinessException(ErrorCode.VAULT_KEY_REQUIRED, "请提供当前保管箱密钥");
        }
        if (!verify(userId, currentKey)) {
            throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "当前保管箱密钥不正确");
        }
        SecretKey sourceUserKey = deriveKey(currentKey, config.get().getSalt(), config.get().getIterations());
        reencryptAll(userId, sourceUserKey, null, false);
        userKeyRepository.deleteByUserId(userId);
        derivedKeyCache.remove(userId);
    }

    /**
     * 把该用户所有条目从「源密钥」重新加密到「目标密钥」。
     *
     * @param sourceUserKey 源用户密钥；{@code null} 表示源是服务端主密钥
     * @param targetUserKey 目标用户密钥；{@code null} 表示目标是服务端主密钥
     * @param encryptUsernames 是否把明文存储的用户名也加密（仅在「启用」时有意义）
     */
    private void reencryptAll(Long userId, SecretKey sourceUserKey, SecretKey targetUserKey,
                              boolean encryptUsernames) {
        for (VaultItem item : itemRepository.findByUserIdOrderByCreatedAtDesc(userId)) {
            String oldKeyType = item.getKeyType() == null
                ? VaultItem.KEY_TYPE_MASTER : item.getKeyType();
            // 源密钥：条目自己记录的是 USER 就用用户密钥，否则用服务端主密钥
            SecretKey source = VaultItem.KEY_TYPE_USER.equals(oldKeyType) ? sourceUserKey : null;

            String password = decryptWith(source, item.getPasswordCipher());
            String totp = item.getTotpSecretCipher() == null
                ? null : decryptWith(source, item.getTotpSecretCipher());

            item.setPasswordCipher(encryptWith(targetUserKey, password));
            item.setTotpSecretCipher(totp == null ? null : encryptWith(targetUserKey, totp));

            // 用户名：原本就用密文存的，跟着换密钥；
            // 原本明文存的，只在用户明确要求「一并加密用户名」时才转成密文。
            if (Boolean.TRUE.equals(item.getUsernameEncrypted()) && item.getUsernameCipher() != null) {
                String username = decryptWith(source, item.getUsernameCipher());
                item.setUsernameCipher(encryptWith(targetUserKey, username));
            } else if (encryptUsernames && item.getUsername() != null && !item.getUsername().isEmpty()) {
                item.setUsernameCipher(encryptWith(targetUserKey, item.getUsername()));
                item.setUsername(null);
                item.setUsernameEncrypted(true);
            }
            item.setKeyType(targetUserKey != null
                ? VaultItem.KEY_TYPE_USER : VaultItem.KEY_TYPE_MASTER);
            itemRepository.save(item);
        }
    }

    /** 加密：targetUserKey 为 null 表示用服务端主密钥。 */
    private String encryptWith(SecretKey targetUserKey, String plain) {
        if (targetUserKey == null) return cryptoService.doEncrypt(plain);
        return AesGcm.encrypt(targetUserKey, plain);
    }

    /** 解密：sourceUserKey 为 null 表示用服务端主密钥。 */
    private String decryptWith(SecretKey sourceUserKey, String cipher) {
        if (sourceUserKey == null) return cryptoService.doDecrypt(cipher);
        return AesGcm.decrypt(sourceUserKey, cipher);
    }

    // ==================== 派生 ====================

    /** 用配置里的盐 + 用户密钥派生加密密钥，并校验 {@code keyCheck}。 */
    private SecretKey derive(VaultUserKey config, String rawKey) {
        String fp = fingerprint(rawKey);
        CachedKey cached = derivedKeyCache.get(config.getUserId());
        if (cached != null && cached.matches(fp)) {
            return cached.key();
        }
        SecretKey derived = deriveKey(rawKey, config.getSalt(), config.getIterations());
        // 校验：能解开 keyCheck 且内容一致，才算密钥正确
        String check;
        try {
            check = AesGcm.decrypt(derived, config.getKeyCheck());
        } catch (IllegalStateException e) {
            throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "保管箱密钥不正确");
        }
        if (!KEY_CHECK_PLAINTEXT.equals(check)) {
            throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "保管箱密钥不正确");
        }
        derivedKeyCache.put(config.getUserId(),
            new CachedKey(fp, derived, System.currentTimeMillis() + CACHE_TTL_MS));
        return derived;
    }

    /** PBKDF2-HMAC-SHA256 派生 256 位 AES 密钥。 */
    private SecretKey deriveKey(String rawKey, String saltB64, int rounds) {
        try {
            byte[] salt = Base64.getDecoder().decode(saltB64);
            PBEKeySpec spec = new PBEKeySpec(rawKey.toCharArray(), salt, rounds, KEY_LENGTH_BITS);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "保管箱密钥派生失败", e);
        }
    }

    /** 密钥指纹（SHA-256 十六进制），只用于内存缓存索引，不落库、不打印。 */
    private static String fingerprint(String rawKey) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(rawKey.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** 内存缓存条目。 */
    private record CachedKey(String fingerprint, SecretKey key, long expiresAt) {
        boolean matches(String fp) {
            return this.fingerprint.equals(fp) && System.currentTimeMillis() < expiresAt;
        }
    }
}
