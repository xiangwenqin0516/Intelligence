package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;

/**
 * 类别响应。
 */
public record LedgerCategoryResponse(
    Long id,
    String code,
    String name,
    String icon,
    /** EXPENSE / INCOME */
    String kind,
    Integer sortOrder,
    boolean isSystem,
    /** 扩展字段 schema（JSON 字符串） */
    String metaSchema,
    /** 该类别下的流水条数 */
    long entryCount,
    /** 该类别累计金额（区间内支出为正、收入为正） */
    BigDecimal amountSpent
) {}
