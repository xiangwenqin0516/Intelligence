package com.xwq.intelligence.scan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 扫码解析请求。
 */
public record ScanParseRequest(
    @NotBlank(message = "扫码内容不能为空")
    @Size(max = 2000, message = "扫码内容最长 2000 个字符")
    String content
) {}
