package com.xwq.intelligence.subscription.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 订阅视图。
 *
 * @param daysLeft   距下次续费的天数（nextRenewAt 为空时为 null）
 * @param status     OVERDUE / SOON / OK（nextRenewAt 为空时为 OK）
 * @param yearlyCost 折算年成本（MONTHLY=amount*12、QUARTERLY=amount*4、YEARLY=amount、ONCE=amount）
 */
public record SubscriptionResponse(
    Long id,
    String name,
    BigDecimal amount,
    String cycle,
    LocalDate nextRenewAt,
    Long daysLeft,
    String status,
    boolean autoRenew,
    String category,
    int remindDays,
    boolean enabled,
    String note,
    BigDecimal yearlyCost
) {}
