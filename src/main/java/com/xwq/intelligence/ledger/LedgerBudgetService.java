package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.dto.LedgerBudgetRequest;
import com.xwq.intelligence.ledger.dto.LedgerBudgetUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerBudgetResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 预算服务：总额预算 / 分类预算，按月 / 周 / 年周期计算执行进度。
 */
@Service
@RequiredArgsConstructor
public class LedgerBudgetService {

    private final LedgerBudgetRepository budgetRepository;
    private final LedgerEntryRepository entryRepository;
    private final LedgerCategoryRepository categoryRepository;
    private final LedgerAccountRepository accountRepository;

    @Transactional(readOnly = true)
    public List<LedgerBudgetResponse> list(Long userId, LocalDate on) {
        LocalDate day = on == null ? LocalDate.now() : on;
        List<LedgerBudget> budgets = budgetRepository.findByUserIdOrderByScopeAscCategoryCodeAsc(userId);
        List<LedgerBudgetResponse> out = new ArrayList<>();
        for (LedgerBudget b : budgets) {
            out.add(toResponse(userId, b, day));
        }
        return out;
    }

    @Transactional
    public LedgerBudgetResponse create(Long userId, LedgerBudgetRequest req) {
        validateScope(userId, req);
        LedgerBudget b = LedgerBudget.builder()
            .userId(userId)
            .scope(req.scope())
            .categoryCode(req.categoryCode())
            .accountId(req.accountId())
            .period(req.period())
            .amount(req.amount())
            .effectiveFrom(req.effectiveFrom())
            .effectiveTo(req.effectiveTo())
            .rollover(Boolean.TRUE.equals(req.rollover()))
            .build();
        b = budgetRepository.save(b);
        return toResponse(userId, b, LocalDate.now());
    }

    @Transactional
    public LedgerBudgetResponse update(Long userId, Long id, LedgerBudgetUpdateRequest req) {
        LedgerBudget b = require(userId, id);
        if (req.scope() != null) b.setScope(req.scope());
        if (req.categoryCode() != null) b.setCategoryCode(req.categoryCode());
        if (req.accountId() != null) b.setAccountId(req.accountId());
        if (req.period() != null) b.setPeriod(req.period());
        if (req.amount() != null) b.setAmount(req.amount());
        if (req.effectiveFrom() != null) b.setEffectiveFrom(req.effectiveFrom());
        if (req.effectiveTo() != null) b.setEffectiveTo(req.effectiveTo());
        if (req.rollover() != null) b.setRollover(req.rollover());
        // 用合并后的实际值做校验，避免局部更新绕过「分类预算必须指定类别」
        validateScope(userId, b.getScope(), b.getCategoryCode(), b.getAccountId());
        b = budgetRepository.save(b);
        return toResponse(userId, b, LocalDate.now());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        budgetRepository.delete(require(userId, id));
    }

    @Transactional(readOnly = true)
    public LedgerBudget require(Long userId, Long id) {
        return budgetRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_BUDGET_NOT_FOUND, "预算不存在"));
    }

    private void validateScope(Long userId, LedgerBudgetRequest req) {
        validateScope(userId, req.scope(), req.categoryCode(), req.accountId());
    }

    private void validateScope(Long userId, String scope, String categoryCode, Long accountId) {
        if (LedgerConstants.BUDGET_SCOPE_CATEGORY.equals(scope)) {
            if (categoryCode == null || categoryCode.isBlank()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "分类预算必须指定类别");
            }
            if (categoryRepository.findByUserIdAndCode(userId, categoryCode).isEmpty()) {
                throw new BusinessException(ErrorCode.LEDGER_CATEGORY_NOT_FOUND, "类别不存在");
            }
        }
        if (accountId != null
            && accountRepository.findByIdAndUserId(accountId, userId).isEmpty()) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不存在");
        }
    }

    /**
     * 计算某个预算在指定日期所处周期内的执行进度。
     */
    private LedgerBudgetResponse toResponse(Long userId, LedgerBudget b, LocalDate on) {
        LocalDate day = on == null ? LocalDate.now() : on;
        LocalDate periodStart = periodStart(b.getPeriod(), day);
        LocalDate periodEnd = periodEnd(b.getPeriod(), day);
        LocalDate effStart = b.getEffectiveFrom() != null && b.getEffectiveFrom().isAfter(periodStart)
            ? b.getEffectiveFrom() : periodStart;
        LocalDate effEnd = b.getEffectiveTo() != null && b.getEffectiveTo().isBefore(periodEnd)
            ? b.getEffectiveTo() : periodEnd;

        BigDecimal used = BigDecimal.ZERO;
        if (!effEnd.isBefore(effStart)) {
            for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
                if (!LedgerConstants.TYPE_EXPENSE.equals(e.getType())) continue;
                if (e.getOccurredAt().isBefore(effStart) || e.getOccurredAt().isAfter(effEnd)) continue;
                if (LedgerConstants.BUDGET_SCOPE_CATEGORY.equals(b.getScope())
                    && !b.getCategoryCode().equals(e.getCategoryCode())) continue;
                if (b.getAccountId() != null && !b.getAccountId().equals(e.getAccountId())) continue;
                used = used.add(e.getAmount() == null ? BigDecimal.ZERO : e.getAmount());
            }
        }

        BigDecimal amount = b.getAmount() == null ? BigDecimal.ZERO : b.getAmount();
        BigDecimal remaining = amount.subtract(used);
        BigDecimal usagePercent = amount.compareTo(BigDecimal.ZERO) == 0
            ? BigDecimal.ZERO
            : used.multiply(BigDecimal.valueOf(100)).divide(amount, 1, RoundingMode.HALF_UP);

        int daysLeft = Math.max(0, (int) ChronoUnit.DAYS.between(day, effEnd) + 1);
        BigDecimal dailyAvailable = daysLeft > 0
            ? remaining.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.HALF_UP)
            : remaining;

        String status = LedgerConstants.BUDGET_STATUS_OK;
        // M3: 金额为 0 的预算不应因为 0 >= 0 被判成"超支"
        if (amount.signum() > 0 && used.compareTo(amount) >= 0) {
            status = LedgerConstants.BUDGET_STATUS_OVER;
        } else if (amount.signum() > 0
            && usagePercent.compareTo(BigDecimal.valueOf(LedgerConstants.BUDGET_WARNING_PERCENT)) >= 0) {
            status = LedgerConstants.BUDGET_STATUS_WARNING;
        }

        LedgerCategory cat = b.getCategoryCode() == null ? null
            : categoryRepository.findByUserIdAndCode(userId, b.getCategoryCode()).orElse(null);
        LedgerAccount acc = b.getAccountId() == null ? null
            : accountRepository.findByIdAndUserId(b.getAccountId(), userId).orElse(null);

        return new LedgerBudgetResponse(
            b.getId(), b.getScope(),
            b.getCategoryCode(),
            cat == null ? null : cat.getName(),
            cat == null ? null : cat.getIcon(),
            b.getAccountId(),
            acc == null ? null : acc.getName(),
            b.getPeriod(), amount,
            b.getEffectiveFrom(), b.getEffectiveTo(), b.isRollover(),
            used, remaining, usagePercent, daysLeft, dailyAvailable, status,
            b.getCreatedAt(), b.getUpdatedAt()
        );
    }

    /** 周期起始日（含） */
    static LocalDate periodStart(String period, LocalDate day) {
        return switch (period == null ? LedgerConstants.BUDGET_PERIOD_MONTHLY : period) {
            case LedgerConstants.BUDGET_PERIOD_WEEKLY ->
                day.with(DayOfWeek.MONDAY);
            case LedgerConstants.BUDGET_PERIOD_YEARLY ->
                day.withDayOfYear(1);
            default -> YearMonth.from(day).atDay(1);
        };
    }

    /** 周期结束日（含） */
    static LocalDate periodEnd(String period, LocalDate day) {
        return switch (period == null ? LedgerConstants.BUDGET_PERIOD_MONTHLY : period) {
            case LedgerConstants.BUDGET_PERIOD_WEEKLY ->
                day.with(DayOfWeek.MONDAY).plusDays(6);
            case LedgerConstants.BUDGET_PERIOD_YEARLY ->
                day.withDayOfYear(day.lengthOfYear());
            default -> YearMonth.from(day).atEndOfMonth();
        };
    }
}
