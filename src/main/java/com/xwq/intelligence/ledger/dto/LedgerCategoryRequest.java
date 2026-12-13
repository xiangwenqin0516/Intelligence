package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 类别新增/修改请求。
 */
public record LedgerCategoryRequest(
    @Size(max = 50)
    String code,

    @NotBlank(message = "类别名称不能为空")
    @Size(max = 50)
    String name,

    @Size(max = 20)
    String icon,

    /** EXPENSE / INCOME */
    String kind,

    Integer sortOrder,

    /** 扩展字段 schema（JSON 字符串） */
    String metaSchema
) {}
