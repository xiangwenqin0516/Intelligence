package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 记账周报 / 月报响应。
 *
 * @param period          weekly / monthly
 * @param from            统计起始日期（含）
 * @param to              统计结束日期（含）
 * @param title           报表标题（如「2026年12月月报」「2026-12-21 ~ 2026-12-27 周报」）
 * @param totalIncome     区间收入合计
 * @param totalExpense    区间支出合计
 * @param balance         结余 = 收入 - 支出
 * @param count           区间流水条数
 * @param avgExpensePerDay 区间日均支出
 * @param topCategories   支出类别前 5（按金额降序）
 * @param narrative       3~5 句中文总结（LLM 生成或模板兜底）
 * @param generatedAt     生成时间（ISO-8601）
 */
public record LedgerReportResponse(
    String period,
    String from,
    String to,
    String title,
    BigDecimal totalIncome,
    BigDecimal totalExpense,
    BigDecimal balance,
    int count,
    BigDecimal avgExpensePerDay,
    List<TopCategory> topCategories,
    String narrative,
    String generatedAt
) {
    public record TopCategory(
        String code,
        String name,
        String icon,
        BigDecimal amount,
        BigDecimal percent,
        int count
    ) {}
}
