package com.xwq.intelligence.user;

/**
 * 请求来源上下文，仅用于绑定 / 解绑审计。
 *
 * @param source    MINI / WEB / UNKNOWN
 * @param ip        客户端 IP（取 X-Forwarded-For 首段，回退到 remoteAddr）
 * @param userAgent 客户端 User-Agent
 */
public record WxRequestContext(String source, String ip, String userAgent) {

    public static WxRequestContext unknown() {
        return new WxRequestContext(WxBindLog.SOURCE_UNKNOWN, null, null);
    }
}
