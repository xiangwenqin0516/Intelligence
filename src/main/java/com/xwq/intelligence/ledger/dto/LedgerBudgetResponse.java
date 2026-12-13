package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 预算响应（含当前周期的执行进度）。
 */
public record LedgerBudgetResponse(
    Long id,
    /** TOTAL / CATEGORY */
    String scope,
    String categoryCode,
    String categoryName,
    String categoryIcon,
    Long accountId,
    String accountName,
    /** MONTHLY / WEEKLY / YEARLY */
    String period,
    BigDecimal amount,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    boolean rollover,
    /** 当前周期已用 */
    BigDecimal used,
    /** 当前周期剩余（可为负） */
    BigDecimal remaining,
    /** 使用率百分比 0-100+ */
    BigDecimal usagePercent,
    /** 当前周期剩余天数 */
    int daysLeft,
    /** 日均可用金额 */
    BigDecimal dailyAvailable,
    /** OK / WARNING / OVER */
    String status,
    Instant createdAt,
    Instant updatedAt
) {}
