package com.xwq.intelligence.expense.dto;

import com.xwq.intelligence.expense.ExpenseCategory;

/**
 * 类别响应（含解析后的 metaSchema 字段列表）。
 */
public record ExpenseCategoryResponse(
    Long id,
    String code,
    String name,
    String icon,
    int sortOrder,
    boolean isSystem,
    String metaSchema  // 原始 JSON 字符串，前端解析
) {
    public static ExpenseCategoryResponse from(ExpenseCategory c) {
        return new ExpenseCategoryResponse(
            c.getId(), c.getCode(), c.getName(), c.getIcon(),
            c.getSortOrder(), c.isSystem(), c.getMetaSchema()
        );
    }
}
