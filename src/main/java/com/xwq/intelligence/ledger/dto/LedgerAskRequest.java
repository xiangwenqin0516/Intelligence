package com.xwq.intelligence.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 自然语言问账请求。
 */
public record LedgerAskRequest(
    @NotBlank(message = "问题不能为空") @Size(max = 200, message = "问题最长 200 字") String question
) {}
