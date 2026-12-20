package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 已登录态解绑微信。
 *
 * @param password 当前账号的登录密码
 */
public record WxUnbindRequest(
    @NotBlank String password
) {}
