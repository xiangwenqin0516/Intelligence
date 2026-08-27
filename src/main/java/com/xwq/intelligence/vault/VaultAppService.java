package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.vault.dto.VaultAppDTO;
import com.xwq.intelligence.vault.dto.VaultAppRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class VaultAppService {

    private final VaultAppRepository appRepository;
    private final VaultItemRepository itemRepository;

    public VaultAppService(VaultAppRepository appRepository, VaultItemRepository itemRepository) {
        this.appRepository = appRepository;
        this.itemRepository = itemRepository;
    }

    @Transactional(readOnly = true)
    public List<VaultAppDTO> list(Long userId) {
        List<VaultApp> apps = appRepository.findByUserIdOrderByNameAsc(userId);
        if (apps.isEmpty()) return List.of();
        // 批量统计 item 数
        Map<Long, Long> counts = itemRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
            .collect(Collectors.groupingBy(VaultItem::getAppId, Collectors.counting()));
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

    @Transactional
    public void delete(Long userId, Long appId) {
        VaultApp app = appRepository.findByIdAndUserId(appId, userId)
            .orElseThrow(notFound());
        // 先删条目
        itemRepository.findByUserIdAndAppIdOrderByCreatedAtDesc(userId, appId)
            .forEach(itemRepository::delete);
        appRepository.delete(app);
    }

    private static java.util.function.Supplier<BusinessException> notFound() {
        return () -> new BusinessException(ErrorCode.VAULT_NOT_FOUND, "Vault app not found");
    }
}
