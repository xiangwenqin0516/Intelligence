package com.xwq.intelligence.fuel.importfeat;

import com.xwq.intelligence.fuel.FuelType;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 小熊油耗 CSV 解析器。
 * <p>官方格式（UTF-8 编码，逗号分隔，共 12 列）：</p>
 * <pre>
 * 日期,时间,里程,油价,费用,油耗,是否加满,燃油类型,备注,是否上次忘记记录,是否油灯亮了,加油站
 * 2024-01-15, 14:52:38, 10000, 7.89, 236.70, 9.97, 1, 95#无铅汽油, , 0, 0, 中石油海淀店
 * </pre>
 * <p>本类只做"解析 + 字段映射"，不写入数据库。错误行直接跳过（不进结果）。</p>
 */
public class XiaoxiongCsvParser {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 解析结果（错误行已剔除） */
    public record ParsedRow(
        int lineNumber,
        LocalDate recordDate,
        BigDecimal odometerKm,
        BigDecimal volumeL,
        BigDecimal pricePerL,
        BigDecimal totalCost,
        boolean isFull,
        FuelType fuelType,
        String station,
        String notes
    ) {}

    public List<ParsedRow> parse(Reader reader) throws IOException {
        List<ParsedRow> out = new ArrayList<>();
        // 逐行解析（手写，简单可靠；标准 CSV 字段可能含逗号，备注里有 '|' 但不含逗号，
        // 这里用逗号 split 已经够用；如果有引号字段，需要换成 commons-csv）
        List<String> lines = readAllLines(reader);
        if (lines.isEmpty()) return out;

        // 检测并跳过 header
        int startIdx = 0;
        String first = lines.get(0).trim();
        if (first.startsWith("日期") || first.toLowerCase().startsWith("date")) {
            startIdx = 1;
        }

        for (int i = startIdx; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.trim().isEmpty()) continue;
            ParsedRow row = parseLine(i + 1, line);
            if (row != null) out.add(row);
        }
        return out;
    }

    private ParsedRow parseLine(int lineNo, String line) {
        // 按逗号切分。备注里可能含管道符 '|'（小熊格式：加油站|地址），不影响。
        String[] parts = line.split(",", -1);
        if (parts.length < 8) {
            // 至少需要：日期、时间、里程、油价、费用、油耗、是否加满、燃油类型
            return null;
        }

        try {
            LocalDate date = LocalDate.parse(parts[0].trim(), DATE_FMT);
            BigDecimal odometer = new BigDecimal(parts[2].trim());
            BigDecimal pricePerL = new BigDecimal(parts[3].trim());
            BigDecimal totalCost = new BigDecimal(parts[4].trim());
            // 油耗（parts[5]）忽略，自己用里程差重算
            boolean isFull = "1".equals(parts[6].trim());
            FuelType fuelType = mapFuelType(parts[7].trim());
            // volumeL = totalCost / pricePerL（注意除零）
            BigDecimal volumeL = pricePerL.compareTo(BigDecimal.ZERO) > 0
                ? totalCost.divide(pricePerL, 3, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
            // 加油站（parts[11]），可能含 "|地址" 后缀，截掉
            String station = parts.length > 11 ? trimToNull(parts[11]) : null;
            if (station != null && station.contains("|")) {
                station = station.substring(0, station.indexOf('|')).trim();
            }
            // 备注（parts[8]）— 跳过 parts[9]、parts[10]
            String notes = parts.length > 8 ? trimToNull(parts[8]) : null;

            return new ParsedRow(lineNo, date, odometer, volumeL, pricePerL, totalCost,
                isFull, fuelType, station, notes);
        } catch (Exception e) {
            // 单行解析失败，跳过
            return null;
        }
    }

    /**
     * 小熊的燃油类型字符串 → 我们的枚举。
     * 支持常见别名：92# / 93# 都映射到 GASOLINE_92（实际市售就是 92 号）。
     */
    private FuelType mapFuelType(String s) {
        if (s == null || s.isBlank()) return FuelType.GASOLINE_95;  // 默认
        String t = s.trim();
        if (t.contains("92") || t.contains("93")) return FuelType.GASOLINE_92;
        if (t.contains("95")) return FuelType.GASOLINE_95;
        if (t.contains("98")) return FuelType.GASOLINE_98;
        if (t.contains("柴油") || t.contains("0#") || t.contains("-10")) return FuelType.DIESEL;
        return FuelType.GASOLINE_95;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static List<String> readAllLines(Reader reader) throws IOException {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = reader.read()) != -1) {
            if (c == '\n') {
                String line = sb.toString();
                if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                out.add(line);
                sb.setLength(0);
            } else {
                sb.append((char) c);
            }
        }
        if (sb.length() > 0) out.add(sb.toString());
        return out;
    }
}
