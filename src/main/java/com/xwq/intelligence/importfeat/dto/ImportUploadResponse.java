package com.xwq.intelligence.importfeat.dto;

import java.util.List;

/**
 * 粘贴导入接口的响应：返回所有识别到的候选项。
 */
public record ImportUploadResponse(
    List<ImportCandidate> candidates,
    Stats stats,
    /** 解析方式：llm / regex */
    String parseMethod
) {
    public record Stats(
        int totalCandidates,
        int highConfidence,
        int lowConfidence
    ) {}
}
