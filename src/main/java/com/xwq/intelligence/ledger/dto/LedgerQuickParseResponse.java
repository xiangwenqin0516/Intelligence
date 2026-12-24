package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 粘贴一句话记账：解析结果（已把类别/账户解析成用户自己的数据）。
 */
public record LedgerQuickParseResponse(
    /** true = 由 LLM 解析；false = 本地关键词规则兜底 */
    boolean llm,
    BigDecimal amount,
    String categoryCode,
    String categoryName,
    String categoryIcon,
    Long accountId,
    String accountName,
    String paymentMethod,
    LocalDate occurredAt,
    String description,
    String merchant
) {}
