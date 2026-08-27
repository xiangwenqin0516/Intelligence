package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record VaultItemRequest(
    @NotNull Long appId,
    @NotBlank @Size(max = 255) String username,
    @NotBlank @Size(max = 1024) String password,
    @Size(max = 500) String url,
    String notes
) {}
