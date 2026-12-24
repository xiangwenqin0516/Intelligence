package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 粘贴一句话记账：解析请求。
 */
public record LedgerQuickParseRequest(
    @NotBlank(message = "内容不能为空") @Size(max = 500, message = "内容最长 500 字") String text
) {}
