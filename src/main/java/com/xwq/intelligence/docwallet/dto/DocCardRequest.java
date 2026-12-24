package com.xwq.intelligence.docwallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 证件/卡包新增/修改请求。
 * <p>更新时 {@code number}：null = 保持原号码不变；空字符串 "" = 清空号码；非空 = 替换。</p>
 */
public record DocCardRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 80, message = "名称最长 80 字") String name,
    /** ID_CARD / PASSPORT / DRIVER_LICENSE / BANK_CARD / SOCIAL_SECURITY / VEHICLE_LICENSE / OTHER */
    String docType,
    String holderName,
    String number,
    LocalDate issuedAt,
    LocalDate expiresAt,
    Integer remindDays,
    Boolean enabled,
    String notes
) {}
