package com.xwq.intelligence.plan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record RecurringBillResponse(
    Long id,
    String name,
    BigDecimal amount,
    String categoryCode,
    String categoryName,
    String categoryIcon,
    Long accountId,
    String accountName,
    String paymentMethod,
    String frequency,
    Integer dayOfMonth,
    Integer monthOfYear,
    LocalDate nextDueDate,
    Long daysLeft,
    /** OVERDUE / SOON / OK */
    String status,
    boolean autoCreate,
    boolean enabled,
    String note
) {}
