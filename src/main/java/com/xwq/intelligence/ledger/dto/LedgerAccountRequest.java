package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 账户新增/修改请求。
 */
public record LedgerAccountRequest(
    @NotBlank(message = "账户名称不能为空")
    @Size(max = 50)
    String name,

    @NotBlank(message = "账户类型不能为空")
    String type,

    @Size(max = 20)
    String icon,

    @Size(max = 8)
    String currency,

    BigDecimal initialBalance,

    BigDecimal creditLimit,

    Boolean isArchived,

    Integer sortOrder
) {}
