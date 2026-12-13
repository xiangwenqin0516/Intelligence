package com.xwq.intelligence.ledger;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * 预置服务：给每个用户首次使用时写入系统账户与系统类别。
 * <p>由 {@code common.DataSeeder} 在应用启动时调用（与 expense 的预置方式一致）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerSeederService {

    private final LedgerAccountRepository accountRepository;
    private final LedgerCategoryService categoryService;
    private final LedgerEntryRepository entryRepository;

    public record PresetAccount(String name, String type, String icon, int sortOrder) {}

    /** 系统预置账户 */
    public static final List<PresetAccount> PRESET_ACCOUNTS = List.of(
        new PresetAccount("现金", LedgerConstants.ACCOUNT_CASH, "💵", 10),
        new PresetAccount("微信", LedgerConstants.ACCOUNT_WECHAT, "💬", 20),
        new PresetAccount("支付宝", LedgerConstants.ACCOUNT_ALIPAY, "🅰️", 30),
        new PresetAccount("银行卡", LedgerConstants.ACCOUNT_BANK_CARD, "💳", 40)
    );

    /**
     * 幂等预置：已有账户或类别就跳过，不覆盖用户改过的名称。
     */
    @Transactional
    public void seedPresetsForUser(Long userId) {
        if (accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId).isEmpty()) {
            for (PresetAccount p : PRESET_ACCOUNTS) {
                accountRepository.save(LedgerAccount.builder()
                    .userId(userId)
                    .name(p.name())
                    .type(p.type())
                    .icon(p.icon())
                    .currency("CNY")
                    .initialBalance(BigDecimal.ZERO)
                    .sortOrder(p.sortOrder())
                    .isArchived(false)
                    .build());
            }
            log.info("Seeded {} ledger accounts for userId={}", PRESET_ACCOUNTS.size(), userId);
        }
        categoryService.seedPresetsForUser(userId);
    }

    /**
     * 惰性预置：首次访问账本时如果该用户还没有任何账户，就补上系统预置。
     * <p>新注册的用户不会经过 {@code DataSeeder}（只在应用启动时跑），
     * 用这个方法让「注册后立刻打开账本」也能拿到默认账户和类别。</p>
     * <p>用户主动删光账户的情况：如果已经有流水就不再补预置，
     * 避免把用户清理干净的账本又塞回 4 个账户。</p>
     *
     * @return true 表示本次真的执行了预置
     */
    @Transactional
    public boolean ensureSeeded(Long userId) {
        if (!accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId).isEmpty()) {
            return false;
        }
        if (!entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId).isEmpty()) {
            return false;
        }
        seedPresetsForUser(userId);
        return true;
    }
}
