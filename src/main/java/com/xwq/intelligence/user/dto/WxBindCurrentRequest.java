package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 已登录态绑定微信。
 *
 * <p>必须重新提交当前密码：绑定成功后该微信号即可免密登录本账号，
 * 相当于一次账号接管授权。如果只凭 JWT 就能绑定，token 一旦泄露，
 * 攻击者就能把自己的微信绑上去长期接管账号。</p>
 *
 * @param code     wx.login() 返回的临时登录凭证（下一步操作时重新获取，不要复用）
 * @param password 当前账号的登录密码
 */
public record WxBindCurrentRequest(
    @NotBlank String code,
    @NotBlank String password
) {}
