package com.xwq.intelligence.ledger.dto;

/**
 * 图片 OCR 记账解析结果。
 *
 * @param ocrText 模型从图片里识别出的原始文字
 * @param parsed  再经 {@code LedgerQuickParseService.parse} 解析出的流水草稿
 */
public record LedgerOcrParseResponse(
    String ocrText,
    LedgerQuickParseResponse parsed
) {}
