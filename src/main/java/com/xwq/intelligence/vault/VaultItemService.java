package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.vault.dto.VaultItemDTO;
import com.xwq.intelligence.vault.dto.VaultItemRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class VaultItemService {

    private static final Logger log = LoggerFactory.getLogger(VaultItemService.class);
    private static final String MASK = "******";

    private final VaultItemRepository itemRepository;
    private final VaultAppRepository appRepository;

    public VaultItemService(VaultItemRepository itemRepository, VaultAppRepository appRepository) {
        this.itemRepository = itemRepository;
        this.appRepository = appRepository;
    }

    @Transactional(readOnly = true)
    public List<VaultItemDTO> list(Long userId, Long appId, String keyword, boolean reveal) {
        List<VaultItem> items = loadItems(userId, appId, keyword);
        // H6: 批量明文下发同样属于敏感访问，写审计日志（与单条 reveal 的 VAULT_REVEAL 对齐）
        if (reveal && !items.isEmpty()) {
            log.info("VAULT_REVEAL_BULK userId={} count={} appId={} keyword={}",
                userId, items.size(), appId, keyword == null ? null : keyword.trim());
        }
        return toDTOs(items, reveal);
    }

    @Transactional(readOnly = true)
    public VaultItemDTO getById(Long userId, Long itemId, boolean reveal) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        String appName = appRepository.findByIdAndUserId(item.getAppId(), userId)
            .map(VaultApp::getName).orElse("(unknown)");
        if (reveal) {
            log.info("VAULT_REVEAL userId={} itemId={}", userId, itemId);
        }
        return reveal ? VaultItemDTO.revealed(item, appName) : VaultItemDTO.masked(item, appName);
    }

    /** 单独获取明文密码（写入操作日志） */
    @Transactional(readOnly = true)
    public String revealPassword(Long userId, Long itemId) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        log.info("VAULT_REVEAL userId={} itemId={}", userId, itemId);
        return item.getPassword();
    }

    /**
     * 生成该条目当前的 TOTP 验证码（6 位，30 秒一换）。
     * <p>只返回验证码与剩余秒数，不下发密钥本身。</p>
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> totpCode(Long userId, Long itemId) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        String secret = item.getTotpSecret();
        if (secret == null || secret.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该条目没有配置 TOTP 两步验证");
        }
        long now = System.currentTimeMillis() / 1000L;
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("code", TotpUtil.code(secret, now));
        out.put("secondsRemaining", TotpUtil.secondsRemaining(now));
        out.put("period", TotpUtil.PERIOD);
        return out;
    }

    @Transactional
    public VaultItemDTO create(Long userId, VaultItemRequest req) {
        if (req.password() == null || req.password().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Password is required");
        }
        VaultApp app = appRepository.findByIdAndUserId(req.appId(), userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Vault app not found"));
        VaultItem item = VaultItem.builder()
            .userId(userId)
            .appId(req.appId())
            .username(req.username())
            .password(req.password())  // Converter 会加密入库
            .url(req.url())
            .notes(req.notes())
            .totpSecret(TotpUtil.normalizeSecret(req.totpSecret()))
            .build();
        item = itemRepository.save(item);
        bumpAppItemCount(app);
        return VaultItemDTO.masked(item, app.getName());
    }

    @Transactional
    public VaultItemDTO update(Long userId, Long itemId, VaultItemRequest req) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        // 切换 app 时校验新 app 也是自己的
        if (req.appId() != null && !req.appId().equals(item.getAppId())) {
            appRepository.findByIdAndUserId(req.appId(), userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Target app not found"));
            item.setAppId(req.appId());
        }
        if (req.username() != null) item.setUsername(req.username());
        if (req.password() != null) item.setPassword(req.password());
        if (req.url() != null) item.setUrl(req.url());
        if (req.notes() != null) item.setNotes(req.notes());
        // TOTP 密钥：null = 不改；空字符串 = 清除；其余按 Base32 / otpauth 链接规范化
        if (req.totpSecret() != null) {
            item.setTotpSecret(TotpUtil.normalizeSecret(req.totpSecret()));
        }
        item = itemRepository.save(item);
        String appName = appRepository.findById(item.getAppId()).map(VaultApp::getName).orElse("(unknown)");
        return VaultItemDTO.masked(item, appName);
    }

    @Transactional
    public void delete(Long userId, Long itemId) {
        VaultItem item = itemRepository.findByIdAndUserId(itemId, userId)
            .orElseThrow(notFound());
        itemRepository.delete(item);
        appRepository.findByIdAndUserId(item.getAppId(), userId)
            .ifPresent(this::bumpAppItemCount);
    }

    private List<VaultItem> loadItems(Long userId, Long appId, String keyword) {
        if (keyword != null && !keyword.isBlank()) {
            List<VaultItem> hits = itemRepository.searchByUserAndKeyword(userId, keyword.trim());
            // H13: appId 与 keyword 同时传时，两个条件都要生效（此前 keyword 分支直接把 appId 丢了）
            if (appId != null) {
                return hits.stream().filter(i -> appId.equals(i.getAppId())).toList();
            }
            return hits;
        }
        if (appId != null) {
            return itemRepository.findByUserIdAndAppIdOrderByCreatedAtDesc(userId, appId);
        }
        return itemRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    private List<VaultItemDTO> toDTOs(List<VaultItem> items, boolean reveal) {
        if (items.isEmpty()) return List.of();
        Map<Long, String> appNames = appRepository.findAllById(
            items.stream().map(VaultItem::getAppId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(VaultApp::getId, VaultApp::getName));
        return items.stream()
            .map(item -> reveal
                ? VaultItemDTO.revealed(item, appNames.getOrDefault(item.getAppId(), "(unknown)"))
                : VaultItemDTO.masked(item, appNames.getOrDefault(item.getAppId(), "(unknown)")))
            .toList();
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
