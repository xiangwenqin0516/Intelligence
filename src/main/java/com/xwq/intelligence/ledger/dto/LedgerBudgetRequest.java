package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 预算新增/修改请求。
 */
public record LedgerBudgetRequest(
    /** TOTAL / CATEGORY */
    @NotBlank(message = "预算范围不能为空")
    String scope,

    /** scope=CATEGORY 时必填 */
    String categoryCode,

    /** 可空，null = 所有账户合计 */
    Long accountId,

    /** MONTHLY / WEEKLY / YEARLY */
    @NotBlank(message = "预算周期不能为空")
    String period,

    @NotNull(message = "预算金额不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "预算金额必须大于 0")
    BigDecimal amount,

    @NotNull(message = "生效日期不能为空")
    LocalDate effectiveFrom,

    LocalDate effectiveTo,

    Boolean rollover
) {}
