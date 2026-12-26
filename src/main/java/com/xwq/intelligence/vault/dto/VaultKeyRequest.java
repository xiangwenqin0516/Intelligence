package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 启用/更换保管箱自定义密钥的请求。
 *
 * <ul>
 *   <li>{@code key}：新的自定义密钥（明文，仅在 HTTPS 链路上传输，服务端不落库）；</li>
 *   <li>{@code currentKey}：当前密钥。<b>仅在「更换密钥」时需要</b>——
 *       没有它就无法解开存量条目，会把数据永久锁死，所以服务端强制校验；</li>
 *   <li>{@code encryptUsernames}：启用时是否把<b>所有</b>条目的用户名也一并加密。
 *       默认为 true——自定义密钥的意义就是「库泄露也解不开」，
 *       若历史条目的用户名仍以明文躺在库里，这个承诺就不成立。
 *       用户之后仍可在每条条目上单独关掉「加密用户名」。</li>
 * </ul>
 */
public record VaultKeyRequest(
    @NotBlank @Size(min = 8, max = 256) String key,
    @Size(max = 256) String currentKey,
    /** 启用时是否把所有条目的用户名一并加密；null 视为 true */
    Boolean encryptUsernames
) {}
