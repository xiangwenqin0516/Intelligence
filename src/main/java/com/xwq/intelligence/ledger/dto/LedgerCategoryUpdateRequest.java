package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 类别局部更新请求（H8）。全部可空（null = 不修改），约束只在提供非空值时生效。
 */
public record LedgerCategoryUpdateRequest(
    @Size(max = 50)
    String name,

    @Size(max = 20)
    String icon,

    /** EXPENSE / INCOME */
    @Pattern(regexp = "EXPENSE|INCOME", message = "收支类型只能是 EXPENSE 或 INCOME")
    String kind,

    Integer sortOrder,

    /** 扩展字段 schema（JSON 字符串） */
    String metaSchema
) {}
