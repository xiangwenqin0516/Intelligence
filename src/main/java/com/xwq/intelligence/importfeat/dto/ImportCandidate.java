package com.xwq.intelligence.importfeat.dto;

/**
 * 从用户粘贴的纯文本中解析出的待导入条目。
 * <p>前端可在列表里直接编辑所有字段，确认后提交。</p>
 */
public record ImportCandidate(
    /** 临时 ID（前端用于勾选/编辑的 key） */
    String tempId,
    /** 应用名（如：GitHub、微信） */
    String appName,
    /** 应用里的用户名/账号 */
    String username,
    /** 密码（已解密，明文） */
    String password,
    /** 网址 */
    String url,
    /** 备注 */
    String notes,
    /** 置信度 0-1，< 0.6 标红 */
    double confidence,
    /** 来源标识（例："小米备忘录 2024-01-15"） */
    String source
) {}
