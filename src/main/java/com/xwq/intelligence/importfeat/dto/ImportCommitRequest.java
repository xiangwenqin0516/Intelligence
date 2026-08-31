package com.xwq.intelligence.importfeat.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 用户确认后提交导入的请求体。
 */
public record ImportCommitRequest(
    @NotEmpty
    List<Item> items
) {
    public record Item(
        @NotNull
        Long tempId,        // 对应前端 importCandidate.tempId（任意数字，仅用于追踪）
        String appName,
        String username,
        String password,
        String url,
        String notes
    ) {}
}
