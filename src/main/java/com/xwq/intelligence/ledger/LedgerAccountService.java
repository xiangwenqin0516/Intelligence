package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.dto.LedgerAccountRequest;
import com.xwq.intelligence.ledger.dto.LedgerAccountUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerAccountResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 账户服务。余额不落库，由 {@link LedgerStatsService} 派生。
 */
@Service
@RequiredArgsConstructor
public class LedgerAccountService {

    private final LedgerAccountRepository accountRepository;
    private final LedgerEntryRepository entryRepository;
    private final LedgerStatsService statsService;

    @Transactional(readOnly = true)
    public List<LedgerAccountResponse> list(Long userId) {
        List<LedgerAccount> accounts = accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId);
        if (accounts.isEmpty()) return List.of();

        Map<Long, BigDecimal> balances = statsService.computeBalances(userId);
        Map<Long, Long> counts = statsService.computeEntryCountsByAccount(userId);

        List<LedgerAccountResponse> out = new ArrayList<>(accounts.size());
        for (LedgerAccount a : accounts) {
            out.add(toDto(a, balances.getOrDefault(a.getId(), BigDecimal.ZERO),
                counts.getOrDefault(a.getId(), 0L)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public LedgerAccountResponse get(Long userId, Long id) {
        LedgerAccount a = require(userId, id);
        Map<Long, BigDecimal> balances = statsService.computeBalances(userId);
        Map<Long, Long> counts = statsService.computeEntryCountsByAccount(userId);
        return toDto(a, balances.getOrDefault(a.getId(), BigDecimal.ZERO),
            counts.getOrDefault(a.getId(), 0L));
    }

    /** 取账户（跨用户保护）。已归档账户仍可查到，只是不能新增流水。 */
    @Transactional(readOnly = true)
    public LedgerAccount require(Long userId, Long id) {
        return accountRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不存在"));
    }

    @Transactional
    public LedgerAccountResponse create(Long userId, LedgerAccountRequest req) {
        LedgerAccount a = LedgerAccount.builder()
            .userId(userId)
            .name(req.name().trim())
            .type(req.type())
            .icon(req.icon())
            .currency(req.currency() == null || req.currency().isBlank() ? "CNY" : req.currency())
            .initialBalance(req.initialBalance() == null ? BigDecimal.ZERO : req.initialBalance())
            .creditLimit(req.creditLimit())
            .isArchived(Boolean.TRUE.equals(req.isArchived()))
            .sortOrder(req.sortOrder() == null ? 100 : req.sortOrder())
            .build();
        a = accountRepository.save(a);
        return toDto(a, a.getInitialBalance(), 0L);
    }

    @Transactional
    public LedgerAccountResponse update(Long userId, Long id, LedgerAccountUpdateRequest req) {
        LedgerAccount a = require(userId, id);
        if (req.name() != null && !req.name().isBlank()) a.setName(req.name().trim());
        if (req.type() != null && !req.type().isBlank()) a.setType(req.type());
        if (req.icon() != null) a.setIcon(req.icon());
        if (req.currency() != null && !req.currency().isBlank()) a.setCurrency(req.currency());
        if (req.initialBalance() != null) a.setInitialBalance(req.initialBalance());
        if (req.creditLimit() != null) a.setCreditLimit(req.creditLimit());
        if (req.isArchived() != null) a.setArchived(req.isArchived());
        if (req.sortOrder() != null) a.setSortOrder(req.sortOrder());
        a = accountRepository.save(a);
        return toDto(a, statsService.computeBalances(userId).getOrDefault(a.getId(), BigDecimal.ZERO),
            statsService.computeEntryCountsByAccount(userId).getOrDefault(a.getId(), 0L));
    }

    /**
     * 删除账户。账户下还有流水时拒绝——建议改用归档。
     */
    @Transactional
    public void delete(Long userId, Long id) {
        LedgerAccount a = require(userId, id);
        boolean hasEntries = !entryRepository.findByUserIdAndAccountId(userId, id).isEmpty()
            || !entryRepository.findByUserIdAndTransferAccountId(userId, id).isEmpty();
        if (hasEntries) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_HAS_ENTRIES,
                "账户下还有流水，不能删除；请改用归档");
        }
        accountRepository.delete(a);
    }

    public LedgerAccountResponse toDto(LedgerAccount a, BigDecimal balance, long entryCount) {
        return new LedgerAccountResponse(
            a.getId(), a.getName(), a.getType(), a.getIcon(), a.getCurrency(),
            a.getInitialBalance(), a.getCreditLimit(), balance, a.isArchived(),
            a.getSortOrder(), entryCount, a.getCreatedAt(), a.getUpdatedAt()
        );
    }
}
