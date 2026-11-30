package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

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
    String notes
) {}
