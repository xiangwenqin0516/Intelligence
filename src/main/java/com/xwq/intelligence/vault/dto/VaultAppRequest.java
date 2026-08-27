package com.xwq.intelligence.vault.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VaultAppRequest(
    @NotBlank @Size(max = 100) String name,
    @Size(max = 255) String description,
    @Size(max = 50) String icon
) {}
