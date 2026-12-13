package com.xwq.intelligence.ledger;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.dto.LedgerEntryRequest;
import com.xwq.intelligence.ledger.dto.LedgerEntryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水服务：支出 / 收入 / 转账的增删改查与校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerEntryService {

    private final LedgerEntryRepository entryRepository;
    private final LedgerAccountRepository accountRepository;
    private final LedgerCategoryRepository categoryRepository;
    private final LedgerStatsService statsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 查询 ====================

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> list(Long userId, EntryFilter filter) {
        List<LedgerEntry> entries = entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId);
        List<LedgerEntry> filtered = new ArrayList<>();
        for (LedgerEntry e : entries) {
            if (filter != null && !filter.matches(e)) continue;
            filtered.add(e);
        }
        return toDtos(userId, filtered);
    }

    @Transactional(readOnly = true)
    public LedgerEntryResponse get(Long userId, Long id) {
        return toDto(userId, require(userId, id));
    }

    // ==================== 写入 ====================

    @Transactional
    public LedgerEntryResponse create(Long userId, LedgerEntryRequest req) {
        LedgerAccount account = requireAccount(userId, req.accountId());
        if (account.isArchived()) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户已归档，不能记账");
        }

        String type = resolveType(userId, req.categoryCode());
        Long transferAccountId = null;

        if (LedgerConstants.TYPE_TRANSFER.equals(type)) {
            if (req.transferAccountId() == null) {
                throw new BusinessException(ErrorCode.LEDGER_TRANSFER_TARGET_REQUIRED, "转账需要选择对方账户");
            }
            if (req.transferAccountId().equals(req.accountId())) {
                throw new BusinessException(ErrorCode.LEDGER_TRANSFER_SAME_ACCOUNT, "不能转账给自己");
            }
            LedgerAccount target = requireAccount(userId, req.transferAccountId());
            if (target.isArchived()) {
                throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "对方账户已归档");
            }
            transferAccountId = target.getId();
        } else if (req.transferAccountId() != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只有转账才能指定对方账户");
        }

        checkBalance(userId, req.accountId(), type, req.amount(),
            req.allowNegative(), null);

        LedgerEntry e = LedgerEntry.builder()
            .userId(userId)
            .accountId(account.getId())
            .transferAccountId(transferAccountId)
            .categoryCode(req.categoryCode())
            .type(type)
            .occurredAt(req.occurredAt())
            .amount(req.amount())
            .description(req.description())
            .notes(req.notes())
            .paymentMethod(req.paymentMethod())
            .merchant(req.merchant())
            .metaJson(serializeMeta(req.meta()))
            .build();
        e = entryRepository.save(e);
        return toDto(userId, e);
    }

    @Transactional
    public LedgerEntryResponse update(Long userId, Long id, LedgerEntryRequest req) {
        LedgerEntry e = require(userId, id);
        if (req.categoryCode() == null || req.categoryCode().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "类别不能为空");
        }
        if (req.occurredAt() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "日期不能为空");
        }
        if (req.amount() == null || req.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "金额必须大于 0");
        }

        LedgerAccount account = requireAccount(userId, req.accountId());
        if (account.isArchived()) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户已归档，不能记账");
        }

        // 类型完全由本次提交的 categoryCode 决定，转账可以改回普通收支
        String type = resolveType(userId, req.categoryCode());
        Long transferAccountId = null;
        if (LedgerConstants.TYPE_TRANSFER.equals(type)) {
            if (req.transferAccountId() == null) {
                throw new BusinessException(ErrorCode.LEDGER_TRANSFER_TARGET_REQUIRED, "转账需要选择对方账户");
            }
            if (req.transferAccountId().equals(req.accountId())) {
                throw new BusinessException(ErrorCode.LEDGER_TRANSFER_SAME_ACCOUNT, "不能转账给自己");
            }
            LedgerAccount target = requireAccount(userId, req.transferAccountId());
            if (target.isArchived()) {
                throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "对方账户已归档");
            }
            transferAccountId = target.getId();
        } else if (req.transferAccountId() != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只有转账才能指定对方账户");
        }

        checkBalance(userId, req.accountId(), type, req.amount(),
            req.allowNegative(), e.getId());

        e.setAccountId(account.getId());
        e.setTransferAccountId(transferAccountId);
        e.setCategoryCode(req.categoryCode());
        e.setType(type);
        e.setOccurredAt(req.occurredAt());
        e.setAmount(req.amount());
        e.setDescription(req.description());
        e.setNotes(req.notes());
        e.setPaymentMethod(req.paymentMethod());
        e.setMerchant(req.merchant());
        if (req.meta() != null) e.setMetaJson(serializeMeta(req.meta()));
        e = entryRepository.save(e);
        return toDto(userId, e);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        entryRepository.delete(require(userId, id));
    }

    // ==================== 内部 ====================

    @Transactional(readOnly = true)
    public LedgerEntry require(Long userId, Long id) {
        return entryRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_ENTRY_NOT_FOUND, "流水不存在"));
    }

    private LedgerAccount requireAccount(Long userId, Long id) {
        if (id == null) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不能为空");
        }
        return accountRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不存在"));
    }

    /**
     * 按类别 kind 推导流水类型。
     * <p>转账是例外：前端用 categoryCode = "TRANSFER" 显式指定。</p>
     */
    private String resolveType(Long userId, String categoryCode) {
        if (LedgerConstants.TYPE_TRANSFER.equalsIgnoreCase(categoryCode)) {
            return LedgerConstants.TYPE_TRANSFER;
        }
        LedgerCategory c = categoryRepository.findByUserIdAndCode(userId, categoryCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_CATEGORY_NOT_FOUND, "类别不存在"));
        if (LedgerConstants.KIND_INCOME.equals(c.getKind())) return LedgerConstants.TYPE_INCOME;
        return LedgerConstants.TYPE_EXPENSE;
    }

    /**
     * 余额不足检查。
     * <p>只有显式传 {@code allowNegative=false} 才拦截；不传或传 true 都放行
     * （现实中的超支很常见，记账不该因为余额拦人）。</p>
     *
     * @param excludeEntryId 编辑流水时排除旧流水再计算余额，新增传 null
     */
    private void checkBalance(Long userId, Long accountId, String type,
                              BigDecimal amount, Boolean allowNegative, Long excludeEntryId) {
        if (!Boolean.FALSE.equals(allowNegative)) return;
        if (!LedgerConstants.TYPE_EXPENSE.equals(type)
            && !LedgerConstants.TYPE_TRANSFER.equals(type)) return;

        BigDecimal balance = statsService.computeBalanceExcluding(userId, accountId, excludeEntryId);
        if (balance.compareTo(amount) < 0) {
            throw new BusinessException(ErrorCode.LEDGER_INSUFFICIENT_BALANCE,
                "账户余额不足（当前 " + balance.toPlainString() + "，本次 " + amount.toPlainString() + "）");
        }
    }

    // ==================== DTO ====================

    private List<LedgerEntryResponse> toDtos(Long userId, List<LedgerEntry> entries) {
        if (entries.isEmpty()) return List.of();
        Map<Long, LedgerAccount> accounts = new HashMap<>();
        for (LedgerAccount a : accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            accounts.put(a.getId(), a);
        }
        Map<String, LedgerCategory> cats = new HashMap<>();
        for (LedgerCategory c : categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            cats.put(c.getCode(), c);
        }
        List<LedgerEntryResponse> out = new ArrayList<>(entries.size());
        for (LedgerEntry e : entries) {
            out.add(toDto(e, accounts, cats));
        }
        return out;
    }

    public LedgerEntryResponse toDto(Long userId, LedgerEntry e) {
        Map<Long, LedgerAccount> accounts = new HashMap<>();
        for (LedgerAccount a : accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            accounts.put(a.getId(), a);
        }
        Map<String, LedgerCategory> cats = new HashMap<>();
        for (LedgerCategory c : categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            cats.put(c.getCode(), c);
        }
        return toDto(e, accounts, cats);
    }

    private LedgerEntryResponse toDto(LedgerEntry e,
                                      Map<Long, LedgerAccount> accounts,
                                      Map<String, LedgerCategory> cats) {
        LedgerAccount acc = accounts.get(e.getAccountId());
        LedgerAccount target = e.getTransferAccountId() == null
            ? null : accounts.get(e.getTransferAccountId());
        LedgerCategory cat = cats.get(e.getCategoryCode());
        return new LedgerEntryResponse(
            e.getId(),
            e.getAccountId(),
            acc == null ? "" : acc.getName(),
            acc == null ? "" : acc.getIcon(),
            e.getTransferAccountId(),
            target == null ? null : target.getName(),
            e.getCategoryCode(),
            cat == null ? e.getCategoryCode() : cat.getName(),
            cat == null ? "" : cat.getIcon(),
            e.getType(),
            e.getOccurredAt(),
            e.getAmount(),
            e.getDescription(),
            e.getNotes(),
            e.getPaymentMethod(),
            e.getMerchant(),
            parseMeta(e.getMetaJson()),
            e.getCreatedAt(),
            e.getUpdatedAt()
        );
    }

    private String serializeMeta(Map<String, Object> meta) {
        if (meta == null || meta.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(meta);
        } catch (Exception e) {
            return null;
        }
    }

    public Map<String, Object> parseMeta(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    /** 流水筛选条件 */
    public record EntryFilter(LocalDate from, LocalDate to, String category, String type,
                              Long accountId, String keyword) {
        public boolean matches(LedgerEntry e) {
            if (from != null && e.getOccurredAt().isBefore(from)) return false;
            if (to != null && e.getOccurredAt().isAfter(to)) return false;
            if (category != null && !category.isBlank() && !category.equals(e.getCategoryCode())) return false;
            if (type != null && !type.isBlank() && !type.equals(e.getType())) return false;
            if (accountId != null
                && !accountId.equals(e.getAccountId())
                && !accountId.equals(e.getTransferAccountId())) return false;
            if (keyword != null && !keyword.isBlank()) {
                String kw = keyword.toLowerCase();
                boolean hit = (e.getDescription() != null && e.getDescription().toLowerCase().contains(kw))
                    || (e.getNotes() != null && e.getNotes().toLowerCase().contains(kw))
                    || (e.getMerchant() != null && e.getMerchant().toLowerCase().contains(kw));
                if (!hit) return false;
            }
            return true;
        }
    }
}
