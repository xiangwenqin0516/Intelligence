package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 预算局部更新请求（H8）。全部可空（null = 不修改），约束只在提供非空值时生效。
 */
public record LedgerBudgetUpdateRequest(
    /** TOTAL / CATEGORY */
    @Pattern(regexp = "TOTAL|CATEGORY", message = "预算范围只能是 TOTAL 或 CATEGORY")
    String scope,

    /** scope=CATEGORY 时必填（组合校验由服务层基于合并后的实际值完成） */
    @Size(max = 50)
    String categoryCode,

    /** 可空，null = 所有账户合计 */
    Long accountId,

    /** MONTHLY / WEEKLY / YEARLY */
    @Pattern(regexp = "MONTHLY|WEEKLY|YEARLY", message = "预算周期只能是 MONTHLY、WEEKLY 或 YEARLY")
    String period,

    @DecimalMin(value = "0.0", inclusive = false, message = "预算金额必须大于 0")
    BigDecimal amount,

    LocalDate effectiveFrom,

    LocalDate effectiveTo,

    Boolean rollover
) {}
