package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 绑定微信到已有账号的请求。
 *
 * @param code     wx.login() 返回的临时登录凭证
 * @param username 已有账号的用户名
 * @param password 已有账号的密码
 */
public record WxBindRequest(
    @NotBlank String code,
    @NotBlank String username,
    @NotBlank String password
) {}
