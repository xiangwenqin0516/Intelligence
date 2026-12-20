package com.xwq.intelligence.user.dto;

import java.time.Instant;

/**
 * 微信绑定状态（对外）。
 *
 * <p>刻意<b>不</b>回显 openid / unionid：openid 是免密登录的唯一凭据，
 * 回显给前端等于把它暴露在日志、截图、浏览器历史里。</p>
 *
 * @param bound     是否已绑定微信
 * @param wxBoundAt 绑定时间，未绑定为 null
 * @param canUnbind 是否允许解绑（账号必须仍有可用的登录密码，否则解绑后无法登录）
 */
public record WxBindingDTO(
    boolean bound,
    Instant wxBoundAt,
    boolean canUnbind
) {}
