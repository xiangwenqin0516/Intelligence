package com.xwq.intelligence.importfeat.dto;

import java.util.List;

/**
 * 提交导入的响应：成功导入的数量 + 新建的应用列表。
 */
public record ImportCommitResponse(
    int importedCount,
    List<String> newApps,
    int skippedCount,
    List<String> skippedReasons
) {}
