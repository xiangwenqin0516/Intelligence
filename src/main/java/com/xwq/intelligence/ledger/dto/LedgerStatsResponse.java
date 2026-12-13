package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 记账本统计响应。
 */
public record LedgerStatsResponse(
    String from,
    String to,
    /** 区间内收入合计（不含转账） */
    BigDecimal totalIncome,
    /** 区间内支出合计（不含转账） */
    BigDecimal totalExpense,
    /** 结余 = 收入 - 支出 */
    BigDecimal balance,
    /** 区间内流水条数 */
    int count,
    /** 日均支出 */
    BigDecimal avgExpensePerDay,
    /** 按类别聚合（支出 + 收入） */
    List<ByCategory> byCategory,
    /** 按支付方式聚合 */
    List<ByPaymentMethod> byPaymentMethod,
    /** 按账户聚合 */
    List<ByAccount> byAccount,
    /** 月度趋势 */
    List<MonthlyPoint> monthlyTrend,
    /** 日度趋势（区间内逐日） */
    List<DailyPoint> dailyTrend
) {
    public record ByCategory(
        String code,
        String name,
        String icon,
        String kind,
        int count,
        BigDecimal amount,
        /** 占同方向（支出或收入）总额的百分比 */
        BigDecimal percent
    ) {}

    public record ByPaymentMethod(
        String method,
        String label,
        int count,
        BigDecimal amount,
        BigDecimal percent
    ) {}

    public record ByAccount(
        Long accountId,
        String name,
        String icon,
        BigDecimal expense,
        BigDecimal income,
        /** 账户当前余额（含期初余额与区间外流水） */
        BigDecimal balance
    ) {}

    public record MonthlyPoint(
        String month,
        BigDecimal income,
        BigDecimal expense,
        BigDecimal balance
    ) {}

    public record DailyPoint(
        String date,
        BigDecimal income,
        BigDecimal expense
    ) {}

    public static LedgerStatsResponse empty() {
        return new LedgerStatsResponse(null, null,
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO,
            List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** 支付方式中文名 */
    public static Map<String, String> paymentMethodLabels() {
        return Map.of(
            "CASH", "现金",
            "WECHAT", "微信",
            "ALIPAY", "支付宝",
            "CARD", "银行卡",
            "OTHER", "其他"
        );
    }
}
