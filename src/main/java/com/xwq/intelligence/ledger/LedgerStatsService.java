package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.dto.LedgerBalanceDetail;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse.ByAccount;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse.ByCategory;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse.ByPaymentMethod;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse.DailyPoint;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse.MonthlyPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 统计服务：余额派生 + 收支聚合。
 * <p><b>余额不落库</b>，全部由流水实时聚合，因此天然不会出现「余额和流水对不上」的问题。</p>
 */
@Service
@RequiredArgsConstructor
public class LedgerStatsService {

    private final LedgerEntryRepository entryRepository;
    private final LedgerAccountRepository accountRepository;
    private final LedgerCategoryRepository categoryRepository;

    // ==================== 余额派生 ====================

    /**
     * 计算所有账户的当前余额。
     * <p>规则：余额 = 期初余额 + Σ(流水变动)
     * <ul>
     *   <li>EXPENSE：付款账户 −amount</li>
     *   <li>INCOME：收款账户 +amount</li>
     *   <li>TRANSFER：转出账户 −amount，转入账户 +amount</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> computeBalances(Long userId) {
        return computeBalances(userId, null);
    }

    /**
     * 计算所有账户在指定日期（含）之前的余额。
     */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> computeBalances(Long userId, LocalDate asOf) {
        Map<Long, BigDecimal> result = new HashMap<>();
        for (LedgerAccount a : accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            result.put(a.getId(), a.getInitialBalance() == null ? BigDecimal.ZERO : a.getInitialBalance());
        }
        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            if (asOf != null && e.getOccurredAt().isAfter(asOf)) continue;
            applyToBalance(result, e);
        }
        return result;
    }

    private void applyToBalance(Map<Long, BigDecimal> balances, LedgerEntry e) {
        BigDecimal amount = e.getAmount() == null ? BigDecimal.ZERO : e.getAmount();
        switch (e.getType()) {
            case LedgerConstants.TYPE_EXPENSE -> merge(balances, e.getAccountId(), amount.negate());
            case LedgerConstants.TYPE_INCOME -> merge(balances, e.getAccountId(), amount);
            case LedgerConstants.TYPE_TRANSFER -> {
                merge(balances, e.getAccountId(), amount.negate());
                merge(balances, e.getTransferAccountId(), amount);
            }
            default -> { /* 未知类型忽略 */ }
        }
    }

    private void merge(Map<Long, BigDecimal> balances, Long accountId, BigDecimal delta) {
        if (accountId == null) return;
        balances.merge(accountId, delta, BigDecimal::add);
    }

    /** 每个账户的流水条数（含作为转账对端的） */
    @Transactional(readOnly = true)
    public Map<Long, Long> computeEntryCountsByAccount(Long userId) {
        Map<Long, Long> counts = new HashMap<>();
        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            counts.merge(e.getAccountId(), 1L, Long::sum);
            if (e.getTransferAccountId() != null) {
                counts.merge(e.getTransferAccountId(), 1L, Long::sum);
            }
        }
        return counts;
    }

    /** 每个类别的流水条数 */
    @Transactional(readOnly = true)
    public Map<String, Long> computeEntryCountsByCategory(Long userId) {
        Map<String, Long> counts = new HashMap<>();
        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            counts.merge(e.getCategoryCode(), 1L, Long::sum);
        }
        return counts;
    }

    /** 每个类别的累计金额（支出取正数表示花费，收入取正数表示收入） */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> computeAmountsByCategory(Long userId) {
        Map<String, BigDecimal> amounts = new HashMap<>();
        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            if (LedgerConstants.TYPE_TRANSFER.equals(e.getType())) continue;
            amounts.merge(e.getCategoryCode(),
                e.getAmount() == null ? BigDecimal.ZERO : e.getAmount(), BigDecimal::add);
        }
        return amounts;
    }

    // ==================== 区间统计 ====================

    /**
     * 区间统计：收入 / 支出 / 结余 + 分类 + 支付方式 + 账户 + 月趋势 + 日趋势。
     */
    @Transactional(readOnly = true)
    public LedgerStatsResponse stats(Long userId, LocalDate from, LocalDate to, Long accountId) {
        List<LedgerEntry> all = entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId);
        if (all.isEmpty()) return LedgerStatsResponse.empty();

        LocalDate minDate = all.stream().map(LedgerEntry::getOccurredAt).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate maxDate = all.stream().map(LedgerEntry::getOccurredAt).max(Comparator.naturalOrder()).orElseThrow();
        LocalDate effFrom = from == null ? minDate : from;
        LocalDate effTo = to == null ? maxDate : to;

        List<LedgerEntry> inRange = new ArrayList<>();
        for (LedgerEntry e : all) {
            if (e.getOccurredAt().isBefore(effFrom) || e.getOccurredAt().isAfter(effTo)) continue;
            if (accountId != null
                && !accountId.equals(e.getAccountId())
                && !accountId.equals(e.getTransferAccountId())) continue;
            inRange.add(e);
        }
        inRange.sort(Comparator.comparing(LedgerEntry::getOccurredAt)
            .thenComparing(LedgerEntry::getId));

        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;
        Map<String, BigDecimal> catAmounts = new LinkedHashMap<>();
        Map<String, Integer> catCounts = new LinkedHashMap<>();
        Map<String, BigDecimal> payAmounts = new LinkedHashMap<>();
        Map<String, Integer> payCounts = new LinkedHashMap<>();
        Map<Long, BigDecimal> accExpense = new HashMap<>();
        Map<Long, BigDecimal> accIncome = new HashMap<>();
        Map<YearMonth, BigDecimal[]> monthly = new TreeMap<>();
        Map<LocalDate, BigDecimal[]> daily = new TreeMap<>();

        for (LedgerEntry e : inRange) {
            BigDecimal amount = e.getAmount() == null ? BigDecimal.ZERO : e.getAmount();
            boolean isExpense = LedgerConstants.TYPE_EXPENSE.equals(e.getType());
            boolean isIncome = LedgerConstants.TYPE_INCOME.equals(e.getType());
            if (isExpense) totalExpense = totalExpense.add(amount);
            if (isIncome) totalIncome = totalIncome.add(amount);

            if (!LedgerConstants.TYPE_TRANSFER.equals(e.getType())) {
                catAmounts.merge(e.getCategoryCode(), amount, BigDecimal::add);
                catCounts.merge(e.getCategoryCode(), 1, Integer::sum);
                if (e.getPaymentMethod() != null && !e.getPaymentMethod().isBlank()) {
                    payAmounts.merge(e.getPaymentMethod(), amount, BigDecimal::add);
                    payCounts.merge(e.getPaymentMethod(), 1, Integer::sum);
                }
            }
            if (isExpense) accExpense.merge(e.getAccountId(), amount, BigDecimal::add);
            if (isIncome) accIncome.merge(e.getAccountId(), amount, BigDecimal::add);

            YearMonth ym = YearMonth.from(e.getOccurredAt());
            BigDecimal[] m = monthly.computeIfAbsent(ym, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            if (isIncome) m[0] = m[0].add(amount);
            if (isExpense) m[1] = m[1].add(amount);

            BigDecimal[] d = daily.computeIfAbsent(e.getOccurredAt(), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            if (isIncome) d[0] = d[0].add(amount);
            if (isExpense) d[1] = d[1].add(amount);
        }

        // 分类聚合（带占比）
        List<LedgerCategory> cats = categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId);
        Map<String, LedgerCategory> catMap = new HashMap<>();
        for (LedgerCategory c : cats) catMap.put(c.getCode(), c);

        List<ByCategory> byCategory = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> en : catAmounts.entrySet()) {
            LedgerCategory c = catMap.get(en.getKey());
            BigDecimal base = LedgerConstants.KIND_INCOME.equals(c == null ? null : c.getKind())
                ? totalIncome : totalExpense;
            byCategory.add(new ByCategory(
                en.getKey(),
                c == null ? en.getKey() : c.getName(),
                c == null ? "" : c.getIcon(),
                c == null ? LedgerConstants.KIND_EXPENSE : c.getKind(),
                catCounts.getOrDefault(en.getKey(), 0),
                en.getValue(),
                percent(en.getValue(), base)
            ));
        }
        byCategory.sort((a, b) -> b.amount().compareTo(a.amount()));

        // 支付方式聚合
        List<ByPaymentMethod> byPayment = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> en : payAmounts.entrySet()) {
            byPayment.add(new ByPaymentMethod(
                en.getKey(),
                LedgerConstants.paymentMethodLabel(en.getKey()),
                payCounts.getOrDefault(en.getKey(), 0),
                en.getValue(),
                percent(en.getValue(), totalExpense.add(totalIncome))
            ));
        }
        byPayment.sort((a, b) -> b.amount().compareTo(a.amount()));

        // 账户聚合（余额取当前值）
        Map<Long, BigDecimal> balances = computeBalances(userId);
        List<ByAccount> byAccount = new ArrayList<>();
        for (LedgerAccount a : accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            byAccount.add(new ByAccount(
                a.getId(), a.getName(), a.getIcon(),
                accExpense.getOrDefault(a.getId(), BigDecimal.ZERO),
                accIncome.getOrDefault(a.getId(), BigDecimal.ZERO),
                balances.getOrDefault(a.getId(), BigDecimal.ZERO)
            ));
        }

        // 月趋势
        List<MonthlyPoint> monthlyTrend = new ArrayList<>();
        for (Map.Entry<YearMonth, BigDecimal[]> en : monthly.entrySet()) {
            monthlyTrend.add(new MonthlyPoint(en.getKey().toString(),
                en.getValue()[0], en.getValue()[1], en.getValue()[0].subtract(en.getValue()[1])));
        }

        // 日趋势
        List<DailyPoint> dailyTrend = new ArrayList<>();
        for (Map.Entry<LocalDate, BigDecimal[]> en : daily.entrySet()) {
            dailyTrend.add(new DailyPoint(en.getKey().toString(), en.getValue()[0], en.getValue()[1]));
        }

        long days = ChronoUnit.DAYS.between(effFrom, effTo) + 1;
        BigDecimal avgPerDay = days > 0
            ? totalExpense.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        return new LedgerStatsResponse(
            effFrom.toString(), effTo.toString(),
            totalIncome, totalExpense, totalIncome.subtract(totalExpense),
            inRange.size(), avgPerDay,
            byCategory, byPayment, byAccount, monthlyTrend, dailyTrend
        );
    }

    /**
     * 计算某账户余额，但排除指定的一条流水。
     * <p>编辑流水时用：把旧流水的金额先剔除，再判断新金额会不会透支。</p>
     */
    @Transactional(readOnly = true)
    public BigDecimal computeBalanceExcluding(Long userId, Long accountId, Long excludeEntryId) {
        BigDecimal balance = BigDecimal.ZERO;
        for (LedgerAccount a : accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)) {
            if (a.getId().equals(accountId)) {
                balance = a.getInitialBalance() == null ? BigDecimal.ZERO : a.getInitialBalance();
                break;
            }
        }
        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            if (excludeEntryId != null && excludeEntryId.equals(e.getId())) continue;
            BigDecimal amount = e.getAmount() == null ? BigDecimal.ZERO : e.getAmount();
            boolean isTransfer = LedgerConstants.TYPE_TRANSFER.equals(e.getType());
            if (accountId.equals(e.getAccountId())) {
                if (LedgerConstants.TYPE_INCOME.equals(e.getType())) {
                    balance = balance.add(amount);
                } else {
                    // EXPENSE 与 TRANSFER 转出都让付款方余额减少
                    balance = balance.subtract(amount);
                }
            } else if (isTransfer && accountId.equals(e.getTransferAccountId())) {
                balance = balance.add(amount);
            }
        }
        return balance;
    }

    /**
     * 单账户余额明细（含截止日之前的收入/支出/转入/转出拆分）。
     *
     * @param asOf 截止日期（含），null 表示当前
     */    @Transactional(readOnly = true)
    public LedgerBalanceDetail accountBalance(Long userId, Long accountId, LocalDate asOf) {
        LedgerAccount account = accountRepository.findByIdAndUserId(accountId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不存在"));

        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expense = BigDecimal.ZERO;
        BigDecimal transferIn = BigDecimal.ZERO;
        BigDecimal transferOut = BigDecimal.ZERO;

        for (LedgerEntry e : entryRepository.findByUserIdOrderByOccurredAtDescIdDesc(userId)) {
            if (asOf != null && e.getOccurredAt().isAfter(asOf)) continue;
            BigDecimal amount = e.getAmount() == null ? BigDecimal.ZERO : e.getAmount();
            switch (e.getType()) {
                case LedgerConstants.TYPE_EXPENSE -> {
                    if (accountId.equals(e.getAccountId())) expense = expense.add(amount);
                }
                case LedgerConstants.TYPE_INCOME -> {
                    if (accountId.equals(e.getAccountId())) income = income.add(amount);
                }
                case LedgerConstants.TYPE_TRANSFER -> {
                    if (accountId.equals(e.getAccountId())) transferOut = transferOut.add(amount);
                    if (accountId.equals(e.getTransferAccountId())) transferIn = transferIn.add(amount);
                }
                default -> { /* 未知类型忽略 */ }
            }
        }

        BigDecimal initial = account.getInitialBalance() == null ? BigDecimal.ZERO : account.getInitialBalance();
        BigDecimal balance = initial.add(income).subtract(expense).add(transferIn).subtract(transferOut);

        return new LedgerBalanceDetail(
            account.getId(), account.getName(), account.getIcon(),
            asOf == null ? null : asOf.toString(),
            initial, balance, income, expense, transferIn, transferOut
        );
    }

    /** 百分比（保留 1 位小数），分母为 0 时返回 0 */
    private static BigDecimal percent(BigDecimal part, BigDecimal base) {
        if (base == null || base.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
        return part.multiply(BigDecimal.valueOf(100))
            .divide(base, 1, RoundingMode.HALF_UP);
    }
}
