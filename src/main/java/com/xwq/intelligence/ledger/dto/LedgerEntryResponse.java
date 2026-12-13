package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/**
 * 流水响应。
 */
public record LedgerEntryResponse(
    Long id,
    Long accountId,
    String accountName,
    String accountIcon,
    /** TRANSFER 时的转入账户 */
    Long transferAccountId,
    String transferAccountName,
    String categoryCode,
    String categoryName,
    String categoryIcon,
    /** EXPENSE / INCOME / TRANSFER */
    String type,
    LocalDate occurredAt,
    BigDecimal amount,
    String description,
    String notes,
    String paymentMethod,
    String merchant,
    Map<String, Object> meta,
    Instant createdAt,
    Instant updatedAt
) {}
