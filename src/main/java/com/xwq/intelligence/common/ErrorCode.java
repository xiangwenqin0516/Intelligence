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

    // 微信登录 1030+
    public static final int WX_NOT_CONFIGURED = 1030;
    public static final int WX_CODE_INVALID = 1031;
    public static final int WX_ALREADY_BOUND = 1032;

    // 保管箱 1100+
    public static final int VAULT_NOT_FOUND = 1101;
    public static final int VAULT_ACCESS_DENIED = 1102;
}
