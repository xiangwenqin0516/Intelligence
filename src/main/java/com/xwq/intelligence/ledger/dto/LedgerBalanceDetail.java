package com.xwq.intelligence.ledger.dto;

import java.math.BigDecimal;

/**
 * 单账户余额明细。
 * <p>{@code balance} = 期初余额 + 收入 - 支出 + 转入 - 转出（截止 {@code asOf}）。</p>
 */
public record LedgerBalanceDetail(
    Long accountId,
    String accountName,
    String accountIcon,
    /** 截止日期（含），null 表示当前 */
    String asOf,
    BigDecimal initialBalance,
    /** 截止日余额 */
    BigDecimal balance,
    BigDecimal income,
    BigDecimal expense,
    BigDecimal transferIn,
    BigDecimal transferOut
) {}
