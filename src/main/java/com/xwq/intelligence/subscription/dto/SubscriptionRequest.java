package com.xwq.intelligence.subscription.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 订阅新增/修改请求。
 * <p>{@code cycle} 必须是 MONTHLY / QUARTERLY / YEARLY / ONCE 之一；
 * {@code remindDays} 空则默认 7，越界会夹取到 1..90。</p>
 */
public record SubscriptionRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 80, message = "名称最长 80 字") String name,
    @NotNull(message = "金额不能为空")
    @DecimalMin(value = "0.01", message = "金额必须大于 0") BigDecimal amount,
    /** MONTHLY / QUARTERLY / YEARLY / ONCE */
    String cycle,
    LocalDate nextRenewAt,
    Boolean autoRenew,
    @Size(max = 50, message = "分类最长 50 字") String category,
    Integer remindDays,
    Boolean enabled,
    @Size(max = 200, message = "备注最长 200 字") String note
) {}
