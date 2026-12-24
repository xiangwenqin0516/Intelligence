package com.xwq.intelligence.plan.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 周期账单新增/修改请求。
 * <p>{@code nextDueDate} 不传时由 frequency + dayOfMonth/monthOfYear 从今天推算。</p>
 */
public record RecurringBillRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 100) String name,
    @NotNull(message = "金额不能为空")
    @DecimalMin(value = "0.01", message = "金额必须大于 0") BigDecimal amount,
    @NotBlank(message = "类别不能为空") String categoryCode,
    @NotNull(message = "账户不能为空") Long accountId,
    String paymentMethod,
    /** MONTHLY / YEARLY */
    String frequency,
    Integer dayOfMonth,
    Integer monthOfYear,
    LocalDate nextDueDate,
    Boolean autoCreate,
    Boolean enabled,
    @Size(max = 200) String note
) {}
