package com.xwq.intelligence.fuel.dto;

import java.util.List;

/**
 * 小熊油耗 CSV 导入响应。
 *
 * @param totalRows   解析出的总行数（不含 header）
 * @param imported    实际成功导入数
 * @param duplicates  因重复（同日期 + 同里程，或同日期 + 同油量 + 同金额）而跳过的行数（不计入 imported / skipped）
 * @param skipped     其他失败跳过的行数
 * @param expenseSynced 同步写入 expenses（「加油」费用记录）的条数（重复行若缺费用记录也会补齐）
 * @param skippedReasons 跳过原因（按行号定位）
 * @param importedRows 已导入记录的关键信息（id/日期/里程）
 */
public record ImportFuelCsvResponse(
    int totalRows,
    int imported,
    int duplicates,
    int skipped,
    int expenseSynced,
    List<String> skippedReasons,
    List<ImportedRow> importedRows
) {
    public record ImportedRow(
        Long id,
        String recordDate,
        String odometerKm
    ) {}
}
