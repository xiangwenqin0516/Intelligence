package com.xwq.intelligence.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 微信注册请求：用微信身份创建一个新账号，并把当前微信号绑定上去。
 *
 * <p>与 {@link RegisterRequest} 的校验规则保持一致，区别是多了 {@code code}
 * （wx.login() 拿到的临时凭证，5 分钟有效、只能用一次）。</p>
 *
 * @param code        wx.login() 返回的临时登录凭证
 * @param username    用户名，仅字母数字下划线
 * @param password    登录密码，8-64 位
 * @param displayName 显示名称，可空
 */
public record WxRegisterRequest(
    @NotBlank String code,

    @NotBlank
    @Size(min = 3, max = 50)
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "username must be alphanumeric or underscore")
    String username,

    @NotBlank
    @Size(min = 8, max = 64)
    String password,

    @Size(max = 100)
    String displayName
) {}
