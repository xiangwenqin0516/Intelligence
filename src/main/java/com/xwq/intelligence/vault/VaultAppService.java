package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.vault.dto.VaultAppDTO;
import com.xwq.intelligence.vault.dto.VaultAppRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class VaultAppService {

    private final VaultAppRepository appRepository;
    private final VaultItemRepository itemRepository;

    public VaultAppService(VaultAppRepository appRepository, VaultItemRepository itemRepository) {
        this.appRepository = appRepository;
        this.itemRepository = itemRepository;
    }

    /**
     * 列出当前用户的所有 app,带每个 app 下的 item 数。
     * <p>修正前:用 {@code itemRepository.findByUserIdOrderByCreatedAtDesc(userId)} 把全部
     * item 拉到内存后 groupBy,数据量大时 O(N) 内存 + 一次大查询。改为单条聚合 SQL。</p>
     */
    @Transactional(readOnly = true)
    public List<VaultAppDTO> list(Long userId) {
        List<VaultApp> apps = appRepository.findByUserIdOrderByNameAsc(userId);
        if (apps.isEmpty()) return List.of();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : appRepository.countItemsGroupedByApp(userId)) {
            counts.put((Long) row[0], ((Number) row[1]).longValue());
        }
        return apps.stream()
            .map(a -> new VaultAppDTO(
                a.getId(), a.getName(), a.getDescription(), a.getIcon(),
                counts.getOrDefault(a.getId(), 0L).intValue(),
                a.getCreatedAt(), a.getUpdatedAt()))
            .toList();
    }

    @Transactional
    public VaultAppDTO create(Long userId, VaultAppRequest req) {
        if (appRepository.existsByUserIdAndName(userId, req.name())) {
            throw new BusinessException(ErrorCode.CONFLICT, "App name already exists");
        }
        VaultApp app = VaultApp.builder()
            .userId(userId)
            .name(req.name())
            .description(req.description())
            .icon(req.icon())
            .itemCount(0)
            .build();
        return VaultAppDTO.from(appRepository.save(app));
    }

    @Transactional
    public VaultAppDTO update(Long userId, Long appId, VaultAppRequest req) {
        VaultApp app = appRepository.findByIdAndUserId(appId, userId)
            .orElseThrow(notFound());
        if (req.name() != null && !req.name().equals(app.getName())) {
            if (appRepository.existsByUserIdAndName(userId, req.name())) {
                throw new BusinessException(ErrorCode.CONFLICT, "App name already exists");
            }
            app.setName(req.name());
        }
        if (req.description() != null) app.setDescription(req.description());
        if (req.icon() != null) app.setIcon(req.icon());
        return VaultAppDTO.from(appRepository.save(app));
    }

    /**
     * 删除 app 及其下所有条目。
     * <p>修正前:删除事务可能因异常回滚,导致 app.item_count 计数错位。
     * 修正:删除条目后 {@code flush()} 强制同步,再重算 count。</p>
     */
    @Transactional
    public void delete(Long userId, Long appId) {
        VaultApp app = appRepository.findByIdAndUserId(appId, userId)
            .orElseThrow(notFound());
        itemRepository.findByUserIdAndAppIdOrderByCreatedAtDesc(userId, appId)
            .forEach(itemRepository::delete);
        itemRepository.flush();
        // 重算 item_count(此时 delete 已 flush,count 反映最新状态)
        long count = itemRepository.countByAppId(appId);
        app.setItemCount((int) count);
        appRepository.save(app);
        appRepository.delete(app);
    }

    private static java.util.function.Supplier<BusinessException> notFound() {
        return () -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Vault app not found");
    }
}
