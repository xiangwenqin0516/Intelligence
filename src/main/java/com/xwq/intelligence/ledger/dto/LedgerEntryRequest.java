package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * 流水新增/修改请求。
 * <p>{@code type} 由后端按类别的 kind 推导，前端不传。</p>
 * <p>{@code allowNegative}：余额不足时是否仍然允许记账（默认不拦截现实中的超支场景）。</p>
 */
public record LedgerEntryRequest(
    @NotNull(message = "账户不能为空")
    Long accountId,

    /** TRANSFER 时的转入账户 */
    Long transferAccountId,

    @NotNull(message = "类别不能为空")
    String categoryCode,

    @NotNull(message = "日期不能为空")
    LocalDate occurredAt,

    @NotNull(message = "金额不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "金额必须大于 0")
    BigDecimal amount,

    @Size(max = 200)
    String description,

    String notes,

    String paymentMethod,

    @Size(max = 100)
    String merchant,

    /** 类别扩展字段，key 对应 metaSchema.fields[].key */
    Map<String, Object> meta,

    Boolean allowNegative
) {}
