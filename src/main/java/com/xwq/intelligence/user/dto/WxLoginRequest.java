package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 微信一键登录请求。
 *
 * @param code wx.login() 返回的临时登录凭证（5 分钟有效，只能用一次）
 */
public record WxLoginRequest(
    @NotBlank String code
) {}
