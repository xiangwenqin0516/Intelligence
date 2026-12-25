package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 账户局部更新请求（H8）。
 *
 * <p>与新增共用字段，但全部可空（null = 不修改）。校验约束单独声明为"有值时的上限"，
 * 不能直接复用新增 DTO 的 {@code @NotBlank}，否则只改一个字段的局部更新会被 400 拒绝。</p>
 */
public record LedgerAccountUpdateRequest(
    @Size(max = 50)
    String name,

    @Size(max = 20)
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
