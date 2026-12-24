package com.xwq.intelligence.docwallet.dto;

import java.time.LocalDate;

/**
 * 证件/卡包视图（列表与增改响应均只返回掩码，不返回明文号码）。
 *
 * @param docTypeLabel 证件类型中文名（身份证/护照/驾驶证/银行卡/社保卡/行驶证/其他）
 * @param hasNumber    是否填写了号码
 * @param numberMasked 掩码后的号码（无号码时为 null）
 * @param daysLeft     距到期天数（expiresAt 为空时为 null）
 * @param status       OVERDUE / SOON / OK（expiresAt 为空时为 OK）
 */
public record DocCardResponse(
    Long id,
    String name,
    String docType,
    String docTypeLabel,
    String holderName,
    boolean hasNumber,
    String numberMasked,
    LocalDate issuedAt,
    LocalDate expiresAt,
    Long daysLeft,
    String status,
    int remindDays,
    boolean enabled,
    String notes
) {}
