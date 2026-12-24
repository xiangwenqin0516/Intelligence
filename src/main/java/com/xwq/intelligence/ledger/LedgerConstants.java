package com.xwq.intelligence.ledger;

import java.util.Map;

/**
 * 记账本常量与中文标签。
 * <p>ledger 包内自带，不引用其它业务包。</p>
 */
public final class LedgerConstants {

    private LedgerConstants() {}

    // ===== 类别归属 =====
    public static final String KIND_EXPENSE = "EXPENSE";
    public static final String KIND_INCOME = "INCOME";

    // ===== 流水类型 =====
    public static final String TYPE_EXPENSE = "EXPENSE";
    public static final String TYPE_INCOME = "INCOME";
    public static final String TYPE_TRANSFER = "TRANSFER";

    // ===== 账户类型 =====
    public static final String ACCOUNT_CASH = "CASH";
    public static final String ACCOUNT_WECHAT = "WECHAT";
    public static final String ACCOUNT_ALIPAY = "ALIPAY";
    public static final String ACCOUNT_BANK_CARD = "BANK_CARD";
    public static final String ACCOUNT_CREDIT_CARD = "CREDIT_CARD";
    public static final String ACCOUNT_OTHER = "OTHER";

    // ===== 支付方式 =====
    public static final String PAY_CASH = "CASH";
    public static final String PAY_WECHAT = "WECHAT";
    public static final String PAY_ALIPAY = "ALIPAY";
    public static final String PAY_CARD = "CARD";
    public static final String PAY_OTHER = "OTHER";

    // ===== 预算 =====
    public static final String BUDGET_SCOPE_TOTAL = "TOTAL";
    public static final String BUDGET_SCOPE_CATEGORY = "CATEGORY";
    public static final String BUDGET_PERIOD_MONTHLY = "MONTHLY";
    public static final String BUDGET_PERIOD_WEEKLY = "WEEKLY";
    public static final String BUDGET_PERIOD_YEARLY = "YEARLY";

    public static final String BUDGET_STATUS_OK = "OK";
    public static final String BUDGET_STATUS_WARNING = "WARNING";
    public static final String BUDGET_STATUS_OVER = "OVER";

    /** 预算使用率告警阈值 */
    public static final int BUDGET_WARNING_PERCENT = 80;

    public static final Map<String, String> ACCOUNT_TYPE_LABELS = Map.of(
        ACCOUNT_CASH, "现金",
        ACCOUNT_WECHAT, "微信",
        ACCOUNT_ALIPAY, "支付宝",
        ACCOUNT_BANK_CARD, "银行卡",
        ACCOUNT_CREDIT_CARD, "信用卡",
        ACCOUNT_OTHER, "其他"
    );

    public static final Map<String, String> PAYMENT_METHOD_LABELS = Map.of(
        PAY_CASH, "现金",
        PAY_WECHAT, "微信",
        PAY_ALIPAY, "支付宝",
        PAY_CARD, "银行卡",
        PAY_OTHER, "其他"
    );

    public static String accountTypeLabel(String type) {
        return ACCOUNT_TYPE_LABELS.getOrDefault(type, "其他");
    }

    public static String paymentMethodLabel(String method) {
        return method == null ? "" : PAYMENT_METHOD_LABELS.getOrDefault(method, "其他");
    }

    /** 账户类型 → 默认支付方式（银行卡/信用卡统一归 CARD） */
    public static String paymentMethodForAccountType(String accountType) {
        if (accountType == null) return PAY_OTHER;
        return switch (accountType) {
            case ACCOUNT_CASH -> PAY_CASH;
            case ACCOUNT_WECHAT -> PAY_WECHAT;
            case ACCOUNT_ALIPAY -> PAY_ALIPAY;
            case ACCOUNT_BANK_CARD, ACCOUNT_CREDIT_CARD -> PAY_CARD;
            default -> PAY_OTHER;
        };
    }

    public static boolean isValidPaymentMethod(String method) {
        return method != null && PAYMENT_METHOD_LABELS.containsKey(method);
    }
}
