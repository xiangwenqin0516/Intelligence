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
        /**
         * 追踪用 ID。M7: 原来声明为 Long，但服务端下发的 ImportCandidate.tempId 是
         * "tmp-0" 这种字符串，自己发出去的 ID 回不到自己的请求体。改为 Object：
         * 字符串（服务端原样回传）与数字（旧版前端自增序号）都能接收。
         */
        @NotNull
        Object tempId,
        String appName,
        String username,
        String password,
        String url,
        String notes
    ) {}
}
