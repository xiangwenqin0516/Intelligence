package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 自然语言问账响应。
 *
 * @param question     用户问题（原样回显）
 * @param answer       中文回答
 * @param from         解析出的统计起始日期（含）
 * @param to           解析出的统计结束日期（含）
 * @param totalIncome  区间收入合计
 * @param totalExpense 区间支出合计
 * @param balance      结余 = 收入 - 支出
 * @param count        区间流水条数
 */
public record LedgerAskResponse(
    String question,
    String answer,
    LocalDate from,
    LocalDate to,
    BigDecimal totalIncome,
    BigDecimal totalExpense,
    BigDecimal balance,
    int count
) {}
