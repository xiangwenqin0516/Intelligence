package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.LedgerAccount;
import com.xwq.intelligence.ledger.LedgerAccountRepository;
import com.xwq.intelligence.ledger.LedgerCategory;
import com.xwq.intelligence.ledger.LedgerCategoryRepository;
import com.xwq.intelligence.ledger.LedgerConstants;
import com.xwq.intelligence.ledger.LedgerEntryService;
import com.xwq.intelligence.ledger.dto.LedgerEntryRequest;
import com.xwq.intelligence.plan.dto.RecurringBillRequest;
import com.xwq.intelligence.plan.dto.RecurringBillResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 周期账单：按月/按年重复的支出（房租、会员、还款…）。
 *
 * <p><b>自动入账不依赖定时任务</b>：{@link #listAndMaterialize} 每次被调用时，把所有
 * {@code autoCreate=true} 且 {@code nextDueDate <= today} 的账单补记成记账流水，并把到期日推进到未来。
 * 最多补记 24 期，避免历史很久的账单一次灌爆账本。重复调用是幂等的（到期日已推进）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecurringBillService {

    private static final int MAX_CATCH_UP = 24;
    private static final int REMIND_DAYS = 7;

    private final RecurringBillRepository repository;
    private final LedgerAccountRepository accountRepository;
    private final LedgerCategoryRepository categoryRepository;
    private final LedgerEntryService entryService;

    // ==================== 查询 / 物化 ====================

    /**
     * 列出账单前先把到期的自动入账账单补记成流水。
     */
    @Transactional
    public List<RecurringBillResponse> listAndMaterialize(Long userId) {
        materialize(userId);
        return views(userId);
    }

    @Transactional(readOnly = true)
    public List<RecurringBillResponse> list(Long userId) {
        return views(userId);
    }

    /**
     * 把到期（nextDueDate <= today）的自动账单生成流水并推进到期日。
     */
    @Transactional
    public void materialize(Long userId) {
        LocalDate today = LocalDate.now();
        // H10: 加行锁读取，避免并发入口（账单列表 + 看板）重复入账
        for (RecurringBill b : repository.findByUserIdForUpdate(userId)) {
            if (!b.isEnabled() || !b.isAutoCreate() || b.getNextDueDate() == null) continue;
            int guard = 0;
            while (!b.getNextDueDate().isAfter(today) && guard < MAX_CATCH_UP) {
                if (!canPost(userId, b)) {
                    log.warn("周期账单跳过自动入账（账户或类别不可用）: userId={} billId={}", userId, b.getId());
                    break;
                }
                try {
                    postEntry(userId, b, b.getNextDueDate());
                } catch (BusinessException e) {
                    log.warn("周期账单自动入账失败: userId={} billId={} err={}", userId, b.getId(), e.getMessage());
                    break;
                }
                b.setNextDueDate(advance(b.getFrequency(), b.getDayOfMonth(), b.getMonthOfYear(), b.getNextDueDate()));
                repository.save(b);
                guard++;
            }
        }
    }

    // ==================== 增删改 ====================

    @Transactional
    public RecurringBillResponse create(Long userId, RecurringBillRequest req) {
        LedgerAccount account = requireAccount(userId, req.accountId());
        requireCategory(userId, req.categoryCode());

        String frequency = normalizeFrequency(req.frequency());
        int dayOfMonth = normalizeDay(req.dayOfMonth() != null ? req.dayOfMonth()
            : (req.nextDueDate() != null ? req.nextDueDate().getDayOfMonth() : LocalDate.now().getDayOfMonth()));
        int monthOfYear = normalizeMonth(req.monthOfYear() != null ? req.monthOfYear()
            : (req.nextDueDate() != null ? req.nextDueDate().getMonthValue() : LocalDate.now().getMonthValue()));

        boolean autoCreate = req.autoCreate() == null || req.autoCreate();
        LocalDate nextDue = initialNextDue(LocalDate.now(), frequency, dayOfMonth, monthOfYear,
            req.nextDueDate(), autoCreate);

        RecurringBill b = RecurringBill.builder()
            .userId(userId)
            .name(req.name().trim())
            .amount(req.amount())
            .categoryCode(req.categoryCode())
            .accountId(account.getId())
            .paymentMethod(req.paymentMethod() != null && !req.paymentMethod().isBlank()
                ? req.paymentMethod() : defaultPaymentOf(account.getType()))
            .frequency(frequency)
            .dayOfMonth(dayOfMonth)
            .monthOfYear(monthOfYear)
            .nextDueDate(nextDue)
            .autoCreate(autoCreate)
            .enabled(req.enabled() == null || req.enabled())
            .note(trimToNull(req.note()))
            .build();
        b = repository.save(b);
        return toResponse(userId, b);
    }

    @Transactional
    public RecurringBillResponse update(Long userId, Long id, RecurringBillRequest req) {
        RecurringBill b = require(userId, id);
        LedgerAccount account = requireAccount(userId, req.accountId());
        requireCategory(userId, req.categoryCode());

        String frequency = normalizeFrequency(req.frequency());
        int dayOfMonth = normalizeDay(req.dayOfMonth() != null ? req.dayOfMonth()
            : (req.nextDueDate() != null ? req.nextDueDate().getDayOfMonth() : b.getNextDueDate().getDayOfMonth()));
        int monthOfYear = normalizeMonth(req.monthOfYear() != null ? req.monthOfYear()
            : (req.nextDueDate() != null ? req.nextDueDate().getMonthValue() : b.getNextDueDate().getMonthValue()));

        LocalDate nextDue = req.nextDueDate() != null
            ? req.nextDueDate()
            : computeNextDue(LocalDate.now(), frequency, dayOfMonth, monthOfYear);

        b.setName(req.name().trim());
        b.setAmount(req.amount());
        b.setCategoryCode(req.categoryCode());
        b.setAccountId(account.getId());
        if (req.paymentMethod() != null && !req.paymentMethod().isBlank()) {
            b.setPaymentMethod(req.paymentMethod());
        } else if (b.getPaymentMethod() == null) {
            b.setPaymentMethod(defaultPaymentOf(account.getType()));
        }
        b.setFrequency(frequency);
        b.setDayOfMonth(dayOfMonth);
        b.setMonthOfYear(monthOfYear);
        b.setNextDueDate(nextDue);
        if (req.autoCreate() != null) b.setAutoCreate(req.autoCreate());
        if (req.enabled() != null) b.setEnabled(req.enabled());
        b.setNote(trimToNull(req.note()));
        b = repository.save(b);
        return toResponse(userId, b);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(require(userId, id));
    }

    /**
     * 手动确认一期账单：立即记一笔并把到期日推到下一期（用于 autoCreate=false 或想提前记的用户）。
     */
    @Transactional
    public RecurringBillResponse confirm(Long userId, Long id) {
        RecurringBill b = require(userId, id);
        requireAccount(userId, b.getAccountId());
        requireCategory(userId, b.getCategoryCode());
        postEntry(userId, b, LocalDate.now());
        b.setNextDueDate(advance(b.getFrequency(), b.getDayOfMonth(), b.getMonthOfYear(), b.getNextDueDate()));
        b = repository.save(b);
        return toResponse(userId, b);
    }

    // ==================== 内部 ====================

    @Transactional(readOnly = true)
    public RecurringBill require(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.RECURRING_BILL_NOT_FOUND, "周期账单不存在"));
    }

    private List<RecurringBillResponse> views(Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId).stream().map(b -> toResponse(userId, b)).toList();
    }

    private RecurringBillResponse toResponse(Long userId, RecurringBill b) {
        LedgerAccount acc = accountRepository.findByIdAndUserId(b.getAccountId(), userId).orElse(null);
        LedgerCategory cat = categoryRepository.findByUserIdAndCode(userId, b.getCategoryCode()).orElse(null);
        long days = ChronoUnit.DAYS.between(LocalDate.now(), b.getNextDueDate());
        return new RecurringBillResponse(
            b.getId(), b.getName(), b.getAmount(), b.getCategoryCode(),
            cat == null ? b.getCategoryCode() : cat.getName(),
            cat == null ? "" : (cat.getIcon() == null ? "" : cat.getIcon()),
            b.getAccountId(), acc == null ? "" : acc.getName(),
            b.getPaymentMethod(), b.getFrequency(), b.getDayOfMonth(), b.getMonthOfYear(),
            b.getNextDueDate(), days, TodoService.statusOf(days, REMIND_DAYS),
            b.isAutoCreate(), b.isEnabled(), b.getNote()
        );
    }

    private LedgerAccount requireAccount(Long userId, Long accountId) {
        if (accountId == null) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不能为空");
        }
        LedgerAccount acc = accountRepository.findByIdAndUserId(accountId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户不存在"));
        if (acc.isArchived()) {
            throw new BusinessException(ErrorCode.LEDGER_ACCOUNT_NOT_FOUND, "账户已归档，不能用于周期账单");
        }
        return acc;
    }

    private void requireCategory(Long userId, String categoryCode) {
        categoryRepository.findByUserIdAndCode(userId, categoryCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_CATEGORY_NOT_FOUND, "类别不存在"));
    }

    /** 自动入账前的非异常检查：避免事务里抛业务异常把整批标记回滚 */
    private boolean canPost(Long userId, RecurringBill b) {
        LedgerAccount acc = accountRepository.findByIdAndUserId(b.getAccountId(), userId).orElse(null);
        if (acc == null || acc.isArchived()) return false;
        if (b.getAmount() == null || b.getAmount().signum() <= 0) return false;
        return categoryRepository.findByUserIdAndCode(userId, b.getCategoryCode()).isPresent();
    }

    private void postEntry(Long userId, RecurringBill b, LocalDate occurredAt) {
        // description 记账单名；merchant 不再重复写账单名（列表摘要会拼成「description · merchant」，
        // 之前两处都填同一个名字，界面就显示成「房租 · 房租」）。搜索用的是 description+notes+merchant，
        // 只填 description 照样能搜到。
        LedgerEntryRequest req = new LedgerEntryRequest(
            b.getAccountId(), null, b.getCategoryCode(), occurredAt, b.getAmount(),
            b.getName(), b.getNote(), b.getPaymentMethod(), null, null, true
        );
        entryService.create(userId, req);
    }

    /** 账户类型 → 默认支付方式（与前端联动规则一致） */
    static String defaultPaymentOf(String accountType) {
        if (accountType == null) return LedgerConstants.PAY_OTHER;
        return switch (accountType) {
            case LedgerConstants.ACCOUNT_CASH -> LedgerConstants.PAY_CASH;
            case LedgerConstants.ACCOUNT_WECHAT -> LedgerConstants.PAY_WECHAT;
            case LedgerConstants.ACCOUNT_ALIPAY -> LedgerConstants.PAY_ALIPAY;
            case LedgerConstants.ACCOUNT_BANK_CARD, LedgerConstants.ACCOUNT_CREDIT_CARD -> LedgerConstants.PAY_CARD;
            default -> LedgerConstants.PAY_OTHER;
        };
    }

    /**
     * 新建账单的首期到期日。
     *
     * <p><b>首期不自动入账</b>：自动入账的账单如果首期就落在今天（例如今天恰好是账单日），
     * 直接顺延到下一期。否则保存后第一次加载列表就会立刻补记一笔，看起来像重复扣了当月的钱；
     * 用户想要当月这笔，可以自己用「确认入账」补上。手动确认的账单不受影响（本来就不会自动记）；
     * 显式传入更早的日期也不受影响，仍按补记历史处理。</p>
     */
    static LocalDate initialNextDue(LocalDate today, String frequency, int dayOfMonth, int monthOfYear,
                                    LocalDate explicit, boolean autoCreate) {
        LocalDate nextDue = explicit != null
            ? explicit
            : computeNextDue(today, frequency, dayOfMonth, monthOfYear);
        if (autoCreate && nextDue.equals(today)) {
            nextDue = advance(frequency, dayOfMonth, monthOfYear, nextDue);
        }
        return nextDue;
    }

    static LocalDate computeNextDue(LocalDate today, String frequency, int dayOfMonth, int monthOfYear) {
        if ("YEARLY".equals(frequency)) {
            LocalDate cand = withDayClamped(LocalDate.of(today.getYear(), monthOfYear, 1), dayOfMonth);
            if (cand.isBefore(today)) {
                cand = withDayClamped(LocalDate.of(today.getYear() + 1, monthOfYear, 1), dayOfMonth);
            }
            return cand;
        }
        LocalDate cand = withDayClamped(today.withDayOfMonth(1), dayOfMonth);
        if (cand.isBefore(today)) {
            cand = withDayClamped(today.plusMonths(1).withDayOfMonth(1), dayOfMonth);
        }
        return cand;
    }

    static LocalDate advance(String frequency, Integer dayOfMonth, Integer monthOfYear, LocalDate cur) {
        if ("YEARLY".equals(frequency)) {
            int m = monthOfYear != null ? monthOfYear : cur.getMonthValue();
            int d = dayOfMonth != null ? dayOfMonth : cur.getDayOfMonth();
            LocalDate next = cur.plusYears(1);
            next = withDayClamped(LocalDate.of(next.getYear(), m, 1), d);
            return next;
        }
        int d = dayOfMonth != null ? dayOfMonth : cur.getDayOfMonth();
        LocalDate next = cur.plusMonths(1).withDayOfMonth(1);
        return withDayClamped(next, d);
    }

    private static LocalDate withDayClamped(LocalDate firstOfMonth, int dayOfMonth) {
        int day = Math.min(Math.max(dayOfMonth, 1), firstOfMonth.lengthOfMonth());
        return firstOfMonth.withDayOfMonth(day);
    }

    private static String normalizeFrequency(String frequency) {
        return "YEARLY".equalsIgnoreCase(frequency == null ? "" : frequency.trim()) ? "YEARLY" : "MONTHLY";
    }

    private static int normalizeDay(int day) {
        return Math.max(1, Math.min(31, day));
    }

    private static int normalizeMonth(int month) {
        return Math.max(1, Math.min(12, month));
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
