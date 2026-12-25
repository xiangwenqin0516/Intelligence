package com.xwq.intelligence.scan.dto;

import java.util.Map;

/**
 * 扫码解析结果。
 *
 * @param type           WIFI / URL / BANK_CARD / EXPRESS / TEXT
 * @param title          展示标题（SSID / 域名 / 打码后的卡号 / 单号 / 文本摘要）
 * @param parsed         解析出的结构化字段
 * @param suggestedAction 建议动作 VAULT_ITEM / DOC_CARD / COPY / TEXT
 */
public record ScanParseResponse(
    String type,
    String title,
    Map<String, Object> parsed,
    String suggestedAction
) {}
