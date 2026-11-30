package com.xwq.intelligence.fuel.dto;

import java.util.List;

/**
 * 小熊油耗 CSV 导入响应。
 *
 * @param totalRows   解析出的总行数（不含 header）
 * @param imported    实际成功导入数
 * @param skipped     跳过的行数
 * @param skippedReasons 跳过原因（按行号定位）
 * @param importedRows 已导入记录的关键信息（id/日期/里程）
 */
public record ImportFuelCsvResponse(
    int totalRows,
    int imported,
    int skipped,
    List<String> skippedReasons,
    List<ImportedRow> importedRows
) {
    public record ImportedRow(
        Long id,
        String recordDate,
        String odometerKm
    ) {}
}
