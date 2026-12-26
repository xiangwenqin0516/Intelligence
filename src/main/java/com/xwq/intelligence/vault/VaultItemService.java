package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.vault.dto.VaultItemDTO;
import com.xwq.intelligence.vault.dto.VaultItemRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 保管箱条目业务。
 *
 * <h3>加解密不再由 JPA 转换器完成</h3>
 * <p>改造前 {@code password} 走 {@link EncryptedStringConverter}，Hibernate 在加载实体时自动解密。
 * 引入「用户自定义密钥」后这条路走不通：同一条记录可能用服务端主密钥加密，也可能用用户密钥加密，
 * 而转换器既拿不到用户上下文，也拿不到本次请求带来的密钥。所以改成
 * <b>实体存密文，服务层显式加解密</b>。</p>
 *
 * <h3>密文用哪把钥匙解</h3>
 * <p>由条目自己的 {@code keyType} 决定（{@link VaultItem#KEY_TYPE_MASTER} / {@link VaultItem#KEY_TYPE_USER}），
 * 而不是按「当前用户是否启用了自定义密钥」去猜——这样即使重加密中途失败，存量数据也仍能解开。</p>
 *
 * <h3>关键词搜索改为内存匹配</h3>
 * <p>用户名可能被加密，SQL {@code LIKE} 对密文无意义。所以改为：按用户（和应用）取出条目，
 * 逐条解出用户名后在内存里匹配「用户名 或 备注」。</p>
 */
@Service
public class VaultItemService {

    private static final Logger log = LoggerFactory.getLogger(VaultItemService.class);
    private static final String MASK = "******";

    private final VaultItemRepository itemRepository;
    private final VaultAppRepository appRepository;
    private final CryptoService cryptoService;

    public VaultItemService(VaultItemRepository itemRepository,
                            VaultAppRepository appRepository,
                            CryptoService cryptoService) {
        this.itemRepository = itemRepository;
        this.appRepository = appRepository;
        this.cryptoService = cryptoService;
    }

    @Transactional(readOnly = true)
    public List<VaultItemDTO> list(Long userId, Long appId, String keyword, boolean reveal,
                                   VaultKeyContext keyCtx) {
        rejectWrongKey(keyCtx);
        List<VaultItem> items = loadItems(userId, appId);
        // H6: 批量明文下发同样属于敏感访问，写审计日志（与单条 reveal 的 VAULT_REVEAL 对齐）
        if (reveal && !items.isEmpty()) {
            log.info("VAULT_REVEAL_BULK userId={} count={} appId={} keyword={}",
                userId, items.size(), appId, keyword == null ? null : keyword.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            items = filterByKeyword(items, keyword.trim(), keyCtx);
        }
        return toDTOs(items, reveal, keyCtx);
    }

    @Transactional(readOnly = true)
    public VaultItemDTO getById(Long userId, Long itemId, boolean reveal, VaultKeyContext keyCtx) {
        rejectWrongKey(keyCtx);
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        String appName = appRepository.findByIdAndUserId(item.getAppId(), userId)
            .map(VaultApp::getName).orElse("(unknown)");
        if (reveal) {
            log.info("VAULT_REVEAL userId={} itemId={}", userId, itemId);
        }
        return toDTO(item, appName, reveal, keyCtx);
    }

    /** 单独获取明文密码（写入操作日志） */
    @Transactional(readOnly = true)
    public String revealPassword(Long userId, Long itemId, VaultKeyContext keyCtx) {
        rejectWrongKey(keyCtx);
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        log.info("VAULT_REVEAL userId={} itemId={}", userId, itemId);
        return decryptOf(item, item.getPasswordCipher(), keyCtx);
    }

    /**
     * 生成该条目当前的 TOTP 验证码（6 位，30 秒一换）。
     * <p>只返回验证码与剩余秒数，不下发密钥本身。</p>
     */
    @Transactional(readOnly = true)
    public Map<String, Object> totpCode(Long userId, Long itemId, VaultKeyContext keyCtx) {
        rejectWrongKey(keyCtx);
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        String secret = decryptOf(item, item.getTotpSecretCipher(), keyCtx);
        if (secret == null || secret.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该条目没有配置 TOTP 两步验证");
        }
        long now = System.currentTimeMillis() / 1000L;
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("code", TotpUtil.code(secret, now));
        out.put("secondsRemaining", TotpUtil.secondsRemaining(now));
        out.put("period", TotpUtil.PERIOD);
        return out;
    }

    @Transactional
    public VaultItemDTO create(Long userId, VaultItemRequest req, VaultKeyContext keyCtx) {
        if (req.password() == null || req.password().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Password is required");
        }
        VaultApp app = appRepository.findByIdAndUserId(req.appId(), userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Vault app not found"));

        boolean encryptUsername = req.encryptUsername() != null
            ? req.encryptUsername()
            // 未显式指定时：用户启用了自定义密钥 → 默认加密用户名（否则用户名会以明文躺在库里，
            // 自定义密钥的意义就打了折扣）；未启用 → 默认保持明文（与历史行为一致）。
            : keyCtx.isCustomKeyEnabled();
        String username = req.username() == null ? "" : req.username();

        VaultItem item = VaultItem.builder()
            .userId(userId)
            .appId(req.appId())
            .notes(req.notes())
            .url(req.url())
            .usernameEncrypted(encryptUsername)
            .build();

        // 密码与 TOTP 始终加密；用哪把钥匙取决于当前是否启用了自定义密钥
        SecretKey writeKey = writeKey(keyCtx);
        item.setPasswordCipher(encryptWith(writeKey, req.password()));
        String totp = TotpUtil.normalizeSecret(req.totpSecret());
        item.setTotpSecretCipher(totp == null ? null : encryptWith(writeKey, totp));
        item.setKeyType(writeKey == null ? VaultItem.KEY_TYPE_MASTER : VaultItem.KEY_TYPE_USER);

        if (encryptUsername) {
            // 用户名加密：明文列留空，密文另存
            item.setUsername(null);
            item.setUsernameCipher(encryptWith(writeKey, username));
        } else {
            item.setUsername(username);
            item.setUsernameCipher(null);
        }

        item = itemRepository.save(item);
        bumpAppItemCount(app);
        return toDTO(item, app.getName(), false, keyCtx);
    }

    @Transactional
    public VaultItemDTO update(Long userId, Long itemId, VaultItemRequest req, VaultKeyContext keyCtx) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        // 切换 app 时校验新 app 也是自己的
        if (req.appId() != null && !req.appId().equals(item.getAppId())) {
            appRepository.findByIdAndUserId(req.appId(), userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Target app not found"));
            item.setAppId(req.appId());
        }

        // 「是否加密用户名」：null = 不改；true/false = 切换。
        // 切换时需要把另一侧的数据算出来（加密侧要有明文，明文侧要解出密文）。
        boolean targetEncryptUsername = req.encryptUsername() != null
            ? req.encryptUsername()
            : Boolean.TRUE.equals(item.getUsernameEncrypted());

        // 本次请求是否要写入密文。只要要写，就必须能拿到对应的密钥：
        // 用户启用了自定义密钥却没带对密钥 → 拒绝写入（否则会写出解不开的密文）。
        boolean writesCipher = (req.password() != null)
            || (req.totpSecret() != null)
            || (req.username() != null && targetEncryptUsername)
            || (req.username() == null && req.encryptUsername() != null);
        SecretKey writeKey = null;
        if (writesCipher) {
            writeKey = writeKey(keyCtx);
            // 目标密钥类型与条目当前记录的 keyType 不一致时（只可能出现在密钥切换的边界），
            // 先把条目里所有密文统一迁移到目标密钥。
            String targetType = writeKey == null ? VaultItem.KEY_TYPE_MASTER : VaultItem.KEY_TYPE_USER;
            if (!targetType.equals(item.getKeyType())) {
                migrateToKey(item, writeKey, keyCtx);
            }
        }

        String newUsername = req.username();
        if (newUsername != null) {
            if (targetEncryptUsername) {
                item.setUsername(null);
                item.setUsernameCipher(encryptWith(writeKey, newUsername));
            } else {
                item.setUsername(newUsername);
                item.setUsernameCipher(null);
            }
            item.setUsernameEncrypted(targetEncryptUsername);
        } else if (req.encryptUsername() != null) {
            // 只切换开关、不改用户名：把当前用户名的明文取出来，落到另一侧。
            // 注意不能直接读 usernameCipher —— 明文存储的条目那里是 null，
            // 那样会把用户名直接丢掉。
            String plain = currentUsernamePlain(item, keyCtx);
            if (targetEncryptUsername) {
                item.setUsername(null);
                item.setUsernameCipher(encryptWith(writeKey, plain));
            } else {
                item.setUsername(plain);
                item.setUsernameCipher(null);
            }
            item.setUsernameEncrypted(targetEncryptUsername);
        }

        if (req.password() != null) {
            item.setPasswordCipher(encryptWith(writeKey, req.password()));
            item.setKeyType(writeKey == null ? VaultItem.KEY_TYPE_MASTER : VaultItem.KEY_TYPE_USER);
        }
        if (req.url() != null) item.setUrl(req.url());
        if (req.notes() != null) item.setNotes(req.notes());
        // TOTP 密钥：null = 不改；空字符串 = 清除；其余按 Base32 / otpauth 链接规范化
        if (req.totpSecret() != null) {
            String totp = TotpUtil.normalizeSecret(req.totpSecret());
            item.setTotpSecretCipher(totp == null ? null : encryptWith(writeKey, totp));
            item.setKeyType(writeKey == null ? VaultItem.KEY_TYPE_MASTER : VaultItem.KEY_TYPE_USER);
        }
        item = itemRepository.save(item);
        String appName = appRepository.findById(item.getAppId()).map(VaultApp::getName).orElse("(unknown)");
        return toDTO(item, appName, false, keyCtx);
    }

    /**
     * 把条目里所有密文从「旧密钥」迁移到「目标密钥」。
     *
     * <p>{@code key_type} 只有一列，无法表达「密码用旧钥加密、用户名用新钥加密」这种混合状态，
     * 所以换密钥时必须整体迁移，否则条目的一部分字段会永久解不开。</p>
     *
     * @param targetKey 目标密钥；{@code null} 表示服务端主密钥
     */
    private void migrateToKey(VaultItem item, SecretKey targetKey, VaultKeyContext keyCtx) {
        // 旧密钥：条目记录的是 USER 就用用户密钥解，否则用服务端主密钥
        boolean oldIsUserKey = VaultItem.KEY_TYPE_USER.equals(item.getKeyType());
        if (oldIsUserKey && !keyCtx.hasCustomKey()) {
            // 条目是用用户密钥加密的，而本次请求没带来正确的密钥 → 无法迁移，直接拒绝
            throw new BusinessException(ErrorCode.VAULT_KEY_REQUIRED,
                "该条目用保管箱密钥加密，请先提供保管箱密钥");
        }
        SecretKey oldKey = oldIsUserKey ? keyCtx.requireDerivedKey() : null;

        String password = decryptWith(oldKey, item.getPasswordCipher());
        item.setPasswordCipher(encryptWith(targetKey, password));
        if (item.getTotpSecretCipher() != null) {
            String totp = decryptWith(oldKey, item.getTotpSecretCipher());
            item.setTotpSecretCipher(encryptWith(targetKey, totp));
        }
        if (Boolean.TRUE.equals(item.getUsernameEncrypted()) && item.getUsernameCipher() != null) {
            String username = decryptWith(oldKey, item.getUsernameCipher());
            item.setUsernameCipher(encryptWith(targetKey, username));
        }
        item.setKeyType(targetKey == null ? VaultItem.KEY_TYPE_MASTER : VaultItem.KEY_TYPE_USER);
    }

    /** 用指定密钥解密；key 为 null 表示服务端主密钥。 */
    private String decryptWith(SecretKey key, String cipher) {
        if (cipher == null) return null;
        try {
            return key == null ? cryptoService.doDecrypt(cipher) : AesGcm.decrypt(key, cipher);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.VAULT_DECRYPT_FAILED,
                "保管箱密钥不正确或数据已损坏");
        }
    }

    @Transactional
    public void delete(Long userId, Long itemId) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        itemRepository.delete(item);
        appRepository.findByIdAndUserId(item.getAppId(), userId)
            .ifPresent(this::bumpAppItemCount);
    }

    // ==================== 内部方法 ====================

    /**
     * 请求带了保管箱密钥但<b>密钥是错的</b> → 直接报错。
     *
     * <p>两种失败要分开对待：</p>
     * <ul>
     *   <li><b>没带密钥</b>：降级处理——条目照常列出，用户名留空并标记 {@code locked}，
     *       引导用户去「保管箱密钥」页解锁。这样用户即使忘了密钥也能看到条目清单。</li>
     *   <li><b>带了但不对</b>：必须报错 {@code VAULT_KEY_INVALID(1104)}——否则整份列表
     *       静默变成「全是 🔒」，用户根本看不出是自己密钥打错了，只会以为数据丢了。</li>
     * </ul>
     */
    private void rejectWrongKey(VaultKeyContext keyCtx) {
        if (keyCtx.isKeyRejected()) {
            throw new BusinessException(ErrorCode.VAULT_KEY_INVALID, "保管箱密钥不正确");
        }
    }

    /**
     * 写入时使用的密钥。
     * <p>用户启用了自定义密钥却没带来正确密钥 → 直接拒绝写入，
     * 否则新条目会用主密钥加密，密钥体系就乱了。</p>
     */
    private SecretKey writeKey(VaultKeyContext keyCtx) {
        if (keyCtx.isCustomKeyEnabled()) {
            return keyCtx.requireDerivedKey();
        }
        return null; // 服务端主密钥模式
    }

    /** 用指定密钥加密；key 为 null 表示用服务端主密钥。 */
    private String encryptWith(SecretKey key, String plain) {
        if (plain == null) return null;
        if (key == null) return cryptoService.doEncrypt(plain);
        return AesGcm.encrypt(key, plain);
    }

    /**
     * 按条目自己的 keyType 解密。
     * <p>条目用主密钥加密 → 用主密钥解；条目用用户密钥加密 → 必须本次请求带来正确的用户密钥。</p>
     */
    private String decryptOf(VaultItem item, String cipher, VaultKeyContext keyCtx) {
        if (cipher == null) return null;
        if (VaultItem.KEY_TYPE_USER.equals(item.getKeyType())) {
            return keyCtx.decryptWithUserKey(cipher);
        }
        return cryptoService.doDecrypt(cipher);
    }

    /** 解不出时的兜底：列表场景下不抛异常，只把用户名留空并标记 locked。 */
    private String decryptOrNull(VaultItem item, String cipher, VaultKeyContext keyCtx) {
        try {
            return decryptOf(item, cipher, keyCtx);
        } catch (BusinessException e) {
            if (e.getCode() == ErrorCode.VAULT_KEY_REQUIRED || e.getCode() == ErrorCode.VAULT_KEY_INVALID
                || e.getCode() == ErrorCode.VAULT_DECRYPT_FAILED) {
                return null;
            }
            throw e;
        }
    }

    /**
     * 取条目当前的用户名明文（不管它现在是明文存还是密文存）。
     * <p>用于「切换是否加密用户名」时把明文从一侧搬到另一侧。</p>
     */
    private String currentUsernamePlain(VaultItem item, VaultKeyContext keyCtx) {
        if (Boolean.TRUE.equals(item.getUsernameEncrypted())) {
            return decryptOf(item, item.getUsernameCipher(), keyCtx);
        }
        return item.getUsername();
    }

    private List<VaultItem> loadItems(Long userId, Long appId) {
        if (appId != null) {
            return itemRepository.findByUserIdAndAppIdOrderByCreatedAtDesc(userId, appId);
        }
        return itemRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * 关键词过滤：用户名可能是密文，SQL LIKE 无效，因此解出后在内存里匹配。
     * <p>匹配范围与旧实现一致：用户名 或 备注（备注始终明文）。</p>
     */
    private List<VaultItem> filterByKeyword(List<VaultItem> items, String keyword, VaultKeyContext keyCtx) {
        String lower = keyword.toLowerCase();
        return items.stream()
            .filter(item -> {
                String username = Boolean.TRUE.equals(item.getUsernameEncrypted())
                    ? decryptOrNull(item, item.getUsernameCipher(), keyCtx)
                    : item.getUsername();
                if (username != null && username.toLowerCase().contains(lower)) return true;
                String notes = item.getNotes();
                return notes != null && notes.toLowerCase().contains(lower);
            })
            .toList();
    }

    private List<VaultItemDTO> toDTOs(List<VaultItem> items, boolean reveal, VaultKeyContext keyCtx) {
        if (items.isEmpty()) return List.of();
        Map<Long, String> appNames = appRepository.findAllById(
            items.stream().map(VaultItem::getAppId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(VaultApp::getId, VaultApp::getName));
        return items.stream()
            .map(item -> toDTO(item, appNames.getOrDefault(item.getAppId(), "(unknown)"), reveal, keyCtx))
            .toList();
    }

    private VaultItemDTO toDTO(VaultItem item, String appName, boolean reveal, VaultKeyContext keyCtx) {
        boolean usernameEncrypted = Boolean.TRUE.equals(item.getUsernameEncrypted());
        String username;
        boolean locked = false;
        if (usernameEncrypted) {
            username = decryptOrNull(item, item.getUsernameCipher(), keyCtx);
            locked = username == null;
        } else {
            username = item.getUsername();
        }

        String password = MASK;
        if (reveal) {
            // 明文下发是敏感操作：解不出就保持掩码并标记 locked，
            // 而不是让整个列表因为一条解不开的条目而失败。
            password = decryptOrNull(item, item.getPasswordCipher(), keyCtx);
            if (password == null) {
                password = MASK;
                locked = true;
            }
        }

        return new VaultItemDTO(
            item.getId(), item.getAppId(), appName,
            username, usernameEncrypted, locked,
            password,
            item.getUrl(), item.getNotes(),
            item.getTotpSecretCipher() != null && !item.getTotpSecretCipher().isBlank(),
            item.getCreatedAt(), item.getUpdatedAt()
        );
    }

    private void bumpAppItemCount(VaultApp app) {
        long count = itemRepository.countByAppId(app.getId());
        app.setItemCount((int) count);
        appRepository.save(app);
    }

    private static java.util.function.Supplier<BusinessException> notFound() {
        // 注意：跨用户访问统一返回 not found，不区分 403，避免泄露资源存在性
        return () -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Vault item not found");
    }
}
