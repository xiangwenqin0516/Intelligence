package com.xwq.intelligence.subscription;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.plan.TodoService;
import com.xwq.intelligence.subscription.dto.SubscriptionRequest;
import com.xwq.intelligence.subscription.dto.SubscriptionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 订阅与会员服务：CRUD + 手动续费 + 折算年成本 + 待办看板数据来源。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private static final Set<String> CYCLES = Set.of("MONTHLY", "QUARTERLY", "YEARLY", "ONCE");
    private static final Map<String, String> CYCLE_LABELS = Map.of(
        "MONTHLY", "每月",
        "QUARTERLY", "每季度",
        "YEARLY", "每年",
        "ONCE", "一次性"
    );
    private static final int REMIND_MIN = 1;
    private static final int REMIND_MAX = 90;
    private static final int DEFAULT_REMIND_DAYS = 7;

    private final SubscriptionRepository repository;

    @Transactional(readOnly = true)
    public List<SubscriptionResponse> list(Long userId) {
        LocalDate today = LocalDate.now();
        return repository.findByUserIdOrderByIdAsc(userId).stream()
            .sorted(Comparator
                .comparing(Subscription::getNextRenewAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(s -> s.getName() == null ? "" : s.getName()))
            .map(s -> toResponse(s, today))
            .toList();
    }

    @Transactional
    public SubscriptionResponse create(Long userId, SubscriptionRequest req) {
        String cycle = normalizeCycle(req.cycle(), "MONTHLY");
        Subscription s = Subscription.builder()
            .userId(userId)
            .name(req.name().trim())
            .amount(req.amount())
            .cycle(cycle)
            .nextRenewAt(req.nextRenewAt())
            .autoRenew(req.autoRenew() == null || req.autoRenew())
            .category(trimToNull(req.category()))
            .remindDays(normalizeRemindDays(req.remindDays(), DEFAULT_REMIND_DAYS))
            .enabled(req.enabled() == null || req.enabled())
            .note(trimToNull(req.note()))
            .build();
        s = repository.save(s);
        return toResponse(s, LocalDate.now());
    }

    @Transactional
    public SubscriptionResponse update(Long userId, Long id, SubscriptionRequest req) {
        Subscription s = require(userId, id);
        s.setName(req.name().trim());
        s.setAmount(req.amount());
        s.setCycle(normalizeCycle(req.cycle(), s.getCycle()));
        s.setNextRenewAt(req.nextRenewAt());
        if (req.autoRenew() != null) s.setAutoRenew(req.autoRenew());
        s.setCategory(trimToNull(req.category()));
        if (req.remindDays() != null) {
            s.setRemindDays(normalizeRemindDays(req.remindDays(), DEFAULT_REMIND_DAYS));
        }
        if (req.enabled() != null) s.setEnabled(req.enabled());
        s.setNote(trimToNull(req.note()));
        s = repository.save(s);
        return toResponse(s, LocalDate.now());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(require(userId, id));
    }

    /**
     * 手动续费：把下次续费日推后一个周期。
     * <p>ONCE 不允许续费；base 取「未来最近的续费日」，已过期或未设置则从今天起算。</p>
     */
    @Transactional
    public SubscriptionResponse renew(Long userId, Long id) {
        Subscription s = require(userId, id);
        String cycle = s.getCycle() == null ? "MONTHLY" : s.getCycle();
        if ("ONCE".equals(cycle)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "一次性费用无需续费");
        }
        LocalDate today = LocalDate.now();
        LocalDate base = (s.getNextRenewAt() != null && s.getNextRenewAt().isAfter(today))
            ? s.getNextRenewAt() : today;
        LocalDate next = switch (cycle) {
            case "QUARTERLY" -> base.plusMonths(3);
            case "YEARLY" -> base.plusYears(1);
            default -> base.plusMonths(1);
        };
        s.setNextRenewAt(next);
        s = repository.save(s);
        return toResponse(s, today);
    }

    @Transactional(readOnly = true)
    public Subscription require(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "订阅不存在"));
    }

    /** 周期中文名：每月/每季度/每年/一次性 */
    public static String cycleLabel(String cycle) {
        return cycle == null ? "" : CYCLE_LABELS.getOrDefault(cycle, cycle);
    }

    public SubscriptionResponse toResponse(Subscription s, LocalDate today) {
        LocalDate next = s.getNextRenewAt();
        Long daysLeft = next == null ? null : ChronoUnit.DAYS.between(today, next);
        String status = daysLeft == null ? "OK" : TodoService.statusOf(daysLeft, s.getRemindDays());
        return new SubscriptionResponse(
            s.getId(), s.getName(), s.getAmount(), s.getCycle(), next, daysLeft, status,
            s.isAutoRenew(), s.getCategory(), s.getRemindDays(), s.isEnabled(), s.getNote(),
            yearlyCost(s.getAmount(), s.getCycle())
        );
    }

    /** 折算年成本：MONTHLY=amount*12、QUARTERLY=amount*4、YEARLY=amount、ONCE=amount */
    static BigDecimal yearlyCost(BigDecimal amount, String cycle) {
        if (amount == null) return null;
        return switch (cycle == null ? "" : cycle) {
            case "MONTHLY" -> amount.multiply(BigDecimal.valueOf(12));
            case "QUARTERLY" -> amount.multiply(BigDecimal.valueOf(4));
            default -> amount;
        };
    }

    static String normalizeCycle(String cycle, String fallback) {
        if (cycle == null || cycle.isBlank()) return fallback;
        String c = cycle.trim().toUpperCase();
        if (!CYCLES.contains(c)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的订阅周期：" + cycle);
        }
        return c;
    }

    static int normalizeRemindDays(Integer remindDays, int fallback) {
        if (remindDays == null) return fallback;
        return Math.max(REMIND_MIN, Math.min(REMIND_MAX, remindDays));
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
