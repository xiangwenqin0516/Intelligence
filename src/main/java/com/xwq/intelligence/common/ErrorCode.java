package com.xwq.intelligence.common;

/**
 * 错误码定义。
 * <ul>
 *   <li>0        成功</li>
 *   <li>4xx      客户端错误</li>
 *   <li>5xx      服务端错误</li>
 *   <li>1000+    业务错误(与 HTTP 状态码语义对齐但不强制一致)</li>
 * </ul>
 */
public final class ErrorCode {

    private ErrorCode() {}

    public static final int SUCCESS = 0;

    public static final int BAD_REQUEST = 400;
    public static final int UNAUTHORIZED = 401;
    public static final int FORBIDDEN = 403;
    public static final int NOT_FOUND = 404;
    public static final int CONFLICT = 409;
    public static final int LOCKED = 423;
    public static final int INTERNAL = 500;

    // 业务错误 1000+
    public static final int USER_NOT_FOUND = 1001;
    public static final int USER_ALREADY_EXISTS = 1002;
    public static final int INVALID_CREDENTIALS = 1003;
    public static final int ACCOUNT_LOCKED = 1004;
    public static final int ACCOUNT_DISABLED = 1005;
    public static final int WEAK_PASSWORD = 1006;
    public static final int OLD_PASSWORD_MISMATCH = 1007;
    public static final int CANNOT_DELETE_LAST_ADMIN = 1008;
    public static final int CANNOT_DEMOTE_LAST_ADMIN = 1009;
    public static final int CANNOT_DELETE_SELF = 1010;
    /** 用户名 30 天内只能修改一次，冷却期未到 */
    public static final int USERNAME_CHANGE_TOO_FREQUENT = 1011;

    // 微信登录 / 绑定 1030+
    public static final int WX_NOT_CONFIGURED = 1030;
    public static final int WX_CODE_INVALID = 1031;
    /** 该微信号（openid）已经绑定在另一个账号上 */
    public static final int WX_ALREADY_BOUND = 1032;
    /** 当前账号已经绑定了另一个微信号，需要先解绑 */
    public static final int WX_ALREADY_BOUND_SELF = 1033;
    /** 该微信号尚未绑定任何账号（wx-login 不再自动建号，需引导绑定或注册） */
    public static final int WX_NOT_BOUND = 1034;
    /** 绑定 / 解绑操作过于频繁（独立限流，不影响正常登录） */
    public static final int WX_BIND_RATE_LIMITED = 1035;
    /** 当前账号没有可用的登录密码，无法解绑微信 */
    public static final int WX_UNBIND_NOT_ALLOWED = 1036;

    // 保管箱 1100+
    public static final int VAULT_NOT_FOUND = 1101;
    public static final int VAULT_ACCESS_DENIED = 1102;
    /** 已启用自定义密钥，但本次请求没带密钥 */
    public static final int VAULT_KEY_REQUIRED = 1103;
    /** 本次请求带来的保管箱密钥不正确 */
    public static final int VAULT_KEY_INVALID = 1104;
    /** 解密失败：密钥不对或密文已损坏 */
    public static final int VAULT_DECRYPT_FAILED = 1105;

    // 粘贴导入 / LLM 1200+
    /** 模型调用失败（鉴权失败、额度不足、超时等），message 里带模型返回的原始错误信息 */
    public static final int LLM_CALL_FAILED = 1201;

    // 记账本 1300+
    public static final int LEDGER_CATEGORY_NOT_FOUND = 1301;
    public static final int LEDGER_CATEGORY_HAS_ENTRIES = 1302;
    public static final int LEDGER_ACCOUNT_NOT_FOUND = 1303;
    public static final int LEDGER_ACCOUNT_HAS_ENTRIES = 1304;
    public static final int LEDGER_TYPE_MISMATCH = 1305;
    public static final int LEDGER_TRANSFER_TARGET_REQUIRED = 1306;
    public static final int LEDGER_TRANSFER_SAME_ACCOUNT = 1307;
    public static final int LEDGER_INSUFFICIENT_BALANCE = 1308;
    public static final int LEDGER_BUDGET_NOT_FOUND = 1309;
    public static final int LEDGER_ENTRY_NOT_FOUND = 1310;
    /** 粘贴记账：没能识别出金额等关键信息 */
    public static final int LEDGER_QUICK_PARSE_FAILED = 1311;

    // 待办 / 周期账单 / 保养计划 1400+
    public static final int TODO_NOT_FOUND = 1401;
    public static final int RECURRING_BILL_NOT_FOUND = 1402;
    public static final int MAINTENANCE_PLAN_NOT_FOUND = 1403;
    /** TOTP 密钥格式不合法（不是 Base32，也不是 otpauth:// 链接） */
    public static final int TOTP_SECRET_INVALID = 1404;
}
