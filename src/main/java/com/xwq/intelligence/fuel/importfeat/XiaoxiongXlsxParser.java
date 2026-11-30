package com.xwq.intelligence.fuel.importfeat;

import com.xwq.intelligence.fuel.FuelType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 小熊油耗 xlsx 解析器（POI 实现）。
 * <p>文件结构：每个 xlsx 含 2 个 sheet：<code>&lt;车名&gt;-油耗记录</code> 和 <code>&lt;车名&gt;-费用记录</code>。</p>
 * <p>油耗记录 sheet 列（13 列）：</p>
 * <ol>
 *   <li>日期时间（含时分秒）</li>
 *   <li>总里程</li>
 *   <li>机显单价</li>
 *   <li>加油量</li>
 *   <li>机显金额</li>
 *   <li>实付金额</li>
 *   <li>油号（如 95#）</li>
 *   <li>加满（是/否）</li>
 *   <li>亮灯（是/否，忽略）</li>
 *   <li>漏记（是/否，忽略）</li>
 *   <li>油耗（小熊算的，忽略）</li>
 *   <li>加油站名称</li>
 *   <li>备注</li>
 * </ol>
 * <p>本类按表头名称定位列位置，兼容小熊未来调整列顺序。</p>
 */
public class XiaoxiongXlsxParser {

    public List<XiaoxiongCsvParser.ParsedRow> parse(InputStream in) throws IOException {
        List<XiaoxiongCsvParser.ParsedRow> out = new ArrayList<>();
        try (Workbook wb = new XSSFWorkbook(in)) {
            // 找"油耗记录" sheet（按 sheet 名后缀匹配）
            Sheet fuelSheet = null;
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                String name = wb.getSheetName(i);
                if (name != null && name.contains("油耗记录")) {
                    fuelSheet = wb.getSheetAt(i);
                    break;
                }
            }
            if (fuelSheet == null) {
                // 兜底：取第一个 sheet
                fuelSheet = wb.getSheetAt(0);
            }

            // 找表头行
            Row headerRow = fuelSheet.getRow(0);
            if (headerRow == null) return out;

            // 按表头名称找列位置
            int colDate = -1, colOdo = -1, colPrice = -1, colVolume = -1;
            int colCost = -1, colFuelType = -1, colIsFull = -1, colStation = -1, colNotes = -1;
            int lastCol = headerRow.getLastCellNum();
            for (int c = 0; c < lastCol; c++) {
                Cell cell = headerRow.getCell(c);
                if (cell == null) continue;
                String h = cellAsString(cell).trim();
                if (h.isEmpty()) continue;
                if (colDate < 0 && (h.contains("日期"))) colDate = c;
                else if (colOdo < 0 && (h.contains("里程"))) colOdo = c;
                else if (colPrice < 0 && (h.contains("单价") || h.contains("油价"))) colPrice = c;
                else if (colVolume < 0 && (h.contains("加油量"))) colVolume = c;
                else if (colCost < 0 && (h.contains("实付") || h.contains("机显金额") || h.contains("费用"))) colCost = c;
                else if (colFuelType < 0 && (h.contains("油号") || h.contains("燃油类型"))) colFuelType = c;
                else if (colIsFull < 0 && h.contains("加满")) colIsFull = c;
                else if (colStation < 0 && (h.contains("加油站") || h.contains("加油站点"))) colStation = c;
                else if (colNotes < 0 && h.contains("备注")) colNotes = c;
            }

            // 必要列缺失则放弃
            if (colDate < 0 || colOdo < 0 || colPrice < 0 || colCost < 0) {
                throw new IOException("xlsx 格式不符合预期（缺少日期/里程/单价/费用列）");
            }

            // 逐行解析
            int lastRow = fuelSheet.getLastRowNum();
            for (int r = 1; r <= lastRow; r++) {
                Row row = fuelSheet.getRow(r);
                if (row == null) continue;
                XiaoxiongCsvParser.ParsedRow parsed = parseRow(row, r + 1, colDate, colOdo, colPrice, colVolume,
                    colCost, colFuelType, colIsFull, colStation, colNotes);
                if (parsed != null) out.add(parsed);
            }
        }
        return out;
    }

    private XiaoxiongCsvParser.ParsedRow parseRow(Row row, int lineNo, int colDate, int colOdo,
                                                  int colPrice, int colVolume, int colCost,
                                                  int colFuelType, int colIsFull, int colStation, int colNotes) {
        try {
            LocalDate date = readDateCell(row.getCell(colDate));
            if (date == null) return null;  // 跳过无日期行
            BigDecimal odometer = readDecimalCell(row.getCell(colOdo));
            if (odometer == null) return null;
            BigDecimal pricePerL = readDecimalCell(row.getCell(colPrice));
            if (pricePerL == null) return null;
            BigDecimal totalCost = readDecimalCell(row.getCell(colCost));
            if (totalCost == null) return null;
            // 加油量：直接给，没有的话用 totalCost / pricePerL 反推
            BigDecimal volumeL = readDecimalCell(row.getCell(colVolume));
            if (volumeL == null || volumeL.compareTo(BigDecimal.ZERO) <= 0) {
                volumeL = pricePerL.compareTo(BigDecimal.ZERO) > 0
                    ? totalCost.divide(pricePerL, 3, java.math.RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            }
            // 油号 / 加满 / 加油站 / 备注
            String fuelTypeStr = readStringCell(row.getCell(colFuelType));
            FuelType fuelType = mapFuelType(fuelTypeStr);
            String isFullStr = readStringCell(row.getCell(colIsFull));
            boolean isFull = "是".equals(isFullStr) || "1".equals(isFullStr) || "yes".equalsIgnoreCase(isFullStr);
            String station = trimToNull(readStringCell(row.getCell(colStation)));
            String notes = trimToNull(readStringCell(row.getCell(colNotes)));

            return new XiaoxiongCsvParser.ParsedRow(lineNo, date, odometer, volumeL, pricePerL,
                totalCost, isFull, fuelType, station, notes);
        } catch (Exception e) {
            return null;  // 单行解析失败跳过
        }
    }

    /**
     * xlsx 的油号是短格式（"95#"），CSV 是 "95#无铅汽油"。两边都要识别。
     */
    private FuelType mapFuelType(String s) {
        if (s == null || s.isBlank()) return FuelType.GASOLINE_95;
        String t = s.trim();
        if (t.contains("92") || t.contains("93")) return FuelType.GASOLINE_92;
        if (t.contains("95")) return FuelType.GASOLINE_95;
        if (t.contains("98")) return FuelType.GASOLINE_98;
        if (t.contains("柴油") || t.contains("0#") || t.contains("-10")) return FuelType.DIESEL;
        return FuelType.GASOLINE_95;
    }

    // ========== 单元格读取工具 ==========

    private static String cellAsString(Cell cell) {
        if (cell == null) return "";
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                double n = cell.getNumericCellValue();
                if (n == Math.floor(n) && !Double.isInfinite(n)) {
                    yield String.valueOf((long) n);
                }
                yield String.valueOf(n);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield String.valueOf(cell.getNumericCellValue());
                } catch (Exception e) {
                    yield cell.getStringCellValue();
                }
            }
            default -> "";
        };
    }

    private static String readStringCell(Cell cell) {
        if (cell == null) return null;
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                double n = cell.getNumericCellValue();
                if (n == Math.floor(n) && !Double.isInfinite(n)) {
                    yield String.valueOf((long) n);
                }
                yield String.valueOf(n);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield String.valueOf(cell.getNumericCellValue());
                } catch (Exception e) {
                    yield cell.getStringCellValue();
                }
            }
            default -> null;
        };
    }

    private static BigDecimal readDecimalCell(Cell cell) {
        if (cell == null || cell.getCellType() == CellType.BLANK) return null;
        try {
            return switch (cell.getCellType()) {
                case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue());
                case STRING -> {
                    String s = cell.getStringCellValue().trim();
                    if (s.isEmpty()) yield null;
                    yield new BigDecimal(s);
                }
                case FORMULA -> {
                    try {
                        yield BigDecimal.valueOf(cell.getNumericCellValue());
                    } catch (Exception e) {
                        String s = cell.getStringCellValue().trim();
                        yield s.isEmpty() ? null : new BigDecimal(s);
                    }
                }
                default -> null;
            };
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate readDateCell(Cell cell) {
        if (cell == null) return null;
        try {
            if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                Date d = cell.getDateCellValue();
                return d.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
            }
            if (cell.getCellType() == CellType.STRING) {
                String s = cell.getStringCellValue().trim();
                if (s.isEmpty()) return null;
                // 兼容 "2026-08-31 18:46:52" 和 "2026-08-31" 两种格式
                String datePart = s.length() >= 10 ? s.substring(0, 10) : s;
                return LocalDate.parse(datePart);
            }
        } catch (Exception e) {
            // fallthrough
        }
        return null;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
