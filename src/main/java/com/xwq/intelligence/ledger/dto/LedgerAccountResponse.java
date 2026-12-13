package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 账户响应。{@code balance} 是由期初余额 + 流水聚合派生的实时余额。
 */
public record LedgerAccountResponse(
    Long id,
    String name,
    String type,
    String icon,
    String currency,
    BigDecimal initialBalance,
    BigDecimal creditLimit,
    /** 实时派生余额 */
    BigDecimal balance,
    boolean isArchived,
    Integer sortOrder,
    /** 该账户下的流水条数 */
    long entryCount,
    Instant createdAt,
    Instant updatedAt
) {}
