package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 保管箱条目新增/修改请求。
 * <p>{@code totpSecret}：TOTP 密钥，可传 Base32 或整条 otpauth:// 链接。
 * 更新时 null = 不改；空字符串 = 清除该条目的两步验证。</p>
 * <p>{@code encryptUsername}：是否把用户名也加密入库（<b>条目级</b>开关）。
 * 新建时 null 视为 false；更新时 null = 不改，true/false = 切换。</p>
 */
public record VaultItemRequest(
    @NotNull Long appId,
    @NotBlank @Size(max = 255) String username,
    /**
     * 密码。
     * <p>新建时必填；更新时留空表示「不修改密码」。</p>
     * <p>这里不能用 {@code @NotBlank}——那会让「只改用户名、密码留空」的更新请求
     * 直接 400。非空校验下沉到 {@code VaultItemService.create}。</p>
     */
    @Size(max = 1024) String password,
    @Size(max = 500) String url,
    String notes,
    @Size(max = 512) String totpSecret,
    /** 是否加密用户名（条目级开关） */
    Boolean encryptUsername
) {}
