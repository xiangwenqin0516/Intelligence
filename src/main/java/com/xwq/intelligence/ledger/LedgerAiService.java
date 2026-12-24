package com.xwq.intelligence.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.importfeat.LlmService;
import com.xwq.intelligence.ledger.dto.LedgerAskResponse;
import com.xwq.intelligence.ledger.dto.LedgerOcrParseResponse;
import com.xwq.intelligence.ledger.dto.LedgerQuickParseResponse;
import com.xwq.intelligence.ledger.dto.LedgerReportResponse;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * 记账 AI 入口服务：图片 OCR 记账、自然语言问账、周报/月报。
 * <p>所有回答与总结都要求模型「只使用已算好的数字」；LLM 未启用或失败时退回本地规则/模板，
 * 保证离线也能用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerAiService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 图片大小上限：8MB */
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024;
    /** 错误提示里 OCR 文字的最大回显长度 */
    private static final int OCR_PREVIEW_LEN = 120;
    private static final int TOP_N = 5;

    private final LlmService llmService;
    private final LedgerQuickParseService quickParseService;
    private final LedgerStatsService statsService;
    private final LedgerCategoryRepository categoryRepository;

    // ==================== 4.1 图片 OCR 记账 ====================

    /**
     * 图片 OCR 记账：校验图片 → 视觉模型转写文字 → 复用粘贴记账解析成流水草稿。
     */
    public LedgerOcrParseResponse quickParseImage(Long userId, MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片不能为空");
        }
        if (image.getSize() > MAX_IMAGE_BYTES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片大小不能超过 8MB");
        }
        String contentType = image.getContentType();
        if (contentType == null || !contentType.toLowerCase().startsWith("image/")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只支持上传图片文件（image/*）");
        }
        byte[] bytes;
        try {
            bytes = image.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "读取图片失败：" + e.getMessage());
        }
        if (bytes.length == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片不能为空");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片大小不能超过 8MB");
        }

        String ocrText = llmService.visionOcr(bytes, contentType);
        if (ocrText == null || ocrText.isBlank()) {
            throw new BusinessException(ErrorCode.LEDGER_QUICK_PARSE_FAILED, "图片里没有识别到文字");
        }
        ocrText = ocrText.trim();

        try {
            LedgerQuickParseResponse parsed = quickParseService.parse(userId, ocrText);
            return new LedgerOcrParseResponse(ocrText, parsed);
        } catch (BusinessException e) {
            throw new BusinessException(ErrorCode.LEDGER_QUICK_PARSE_FAILED,
                e.getMessage() + "（识别文字：" + preview(ocrText) + "）");
        }
    }

    // ==================== 4.2 自然语言问账 ====================

    /**
     * 自然语言问账：LLM 解析时间范围 + 类别（本地规则兜底）→ 调统计服务 → 生成中文回答。
     */
    public LedgerAskResponse ask(Long userId, String question) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "问题不能为空");
        }
        List<LedgerCategory> cats = categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId);

        ResolvedQuery resolved = resolveByLlm(q, cats);
        if (resolved == null) {
            resolved = resolveLocally(q, cats);
        }
        LocalDate from = resolved.from();
        LocalDate to = resolved.to();

        LedgerCategory focusCat = null;
        if (resolved.categoryCode() != null && !resolved.categoryCode().isBlank()) {
            for (LedgerCategory c : cats) {
                if (c.getCode().equalsIgnoreCase(resolved.categoryCode())) {
                    focusCat = c;
                    break;
                }
            }
        }

        LedgerStatsResponse stats = statsService.stats(userId, from, to, null);
        BigDecimal totalIncome = stats.totalIncome() == null ? BigDecimal.ZERO : stats.totalIncome();
        BigDecimal totalExpense = stats.totalExpense() == null ? BigDecimal.ZERO : stats.totalExpense();
        BigDecimal balance = totalIncome.subtract(totalExpense);
        int count = stats.count();

        String answer = askByLlm(q, from, to, stats, focusCat);
        if (answer == null || answer.isBlank()) {
            answer = askByTemplate(from, to, stats, focusCat);
        }
        return new LedgerAskResponse(q, answer, from, to, totalIncome, totalExpense, balance, count);
    }

    private ResolvedQuery resolveByLlm(String question, List<LedgerCategory> cats) {
        if (!llmService.isEnabled()) return null;
        StringBuilder catLines = new StringBuilder();
        for (LedgerCategory c : cats) {
            catLines.append("- ").append(c.getCode()).append(": ").append(c.getName())
                .append(" [").append(LedgerConstants.KIND_INCOME.equals(c.getKind()) ? "收入" : "支出").append("]\n");
        }
        if (catLines.length() == 0) catLines.append("（无）\n");
        LocalDate today = LocalDate.now();
        String system = """
            你是一个记账问账助手。根据用户的问题，判断需要查询的日期区间（from / to）以及涉及的类别。
            今天是 %s（%s）。

            用户的记账类别（code: 名称 [收支]）：
            %s
            要求：
            1. from / to 必须是 YYYY-MM-DD 格式的日期，from 不能晚于 to；
            2. category_code 必须是上面类别列表里的 code；问题没有明确涉及某个类别时返回空字符串；
            3. 严格只返回一个 JSON 对象，不要任何解释、不要 markdown 代码块，形如：
            {"from":"YYYY-MM-DD","to":"YYYY-MM-DD","category_code":""}
            """.formatted(today, weekdayLabel(today), catLines);

        String content;
        try {
            content = llmService.complete(system, "用户问题：" + question);
        } catch (BusinessException e) {
            log.warn("问账：LLM 解析查询范围失败，改用本地规则: {}", e.getMessage());
            return null;
        }
        if (content == null || content.isBlank()) return null;
        try {
            String json = stripToJsonObject(content);
            if (json == null) return null;
            JsonNode node = MAPPER.readTree(json);
            if (!node.isObject()) return null;
            LocalDate from = parseDate(textField(node, "from"));
            LocalDate to = parseDate(textField(node, "to"));
            if (from == null || to == null) return null;
            if (from.isAfter(to)) {
                LocalDate tmp = from;
                from = to;
                to = tmp;
            }
            String code = textField(node, "category_code");
            String matched = null;
            if (!code.isBlank()) {
                for (LedgerCategory c : cats) {
                    if (c.getCode().equalsIgnoreCase(code)) {
                        matched = c.getCode();
                        break;
                    }
                }
            }
            return new ResolvedQuery(from, to, matched);
        } catch (Exception e) {
            log.warn("问账：LLM 返回的查询范围无法解析，改用本地规则: {}", e.getMessage());
            return null;
        }
    }

    /** 本地兜底：正则/关键词识别时间词与类别名 */
    private ResolvedQuery resolveLocally(String question, List<LedgerCategory> cats) {
        LocalDate today = LocalDate.now();
        LocalDate from;
        LocalDate to;
        if (question.contains("今天")) {
            from = today;
            to = today;
        } else if (question.contains("昨天")) {
            from = today.minusDays(1);
            to = from;
        } else if (question.contains("上周")) {
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
            from = monday;
            to = monday.plusDays(6);
        } else if (question.contains("本周")) {
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            from = monday;
            to = monday.plusDays(6);
        } else if (question.contains("上个月") || question.contains("上月")) {
            YearMonth ym = YearMonth.from(today).minusMonths(1);
            from = ym.atDay(1);
            to = ym.atEndOfMonth();
        } else if (question.contains("这个月") || question.contains("本月")) {
            YearMonth ym = YearMonth.from(today);
            from = ym.atDay(1);
            to = ym.atEndOfMonth();
        } else if (question.contains("去年")) {
            int y = today.getYear() - 1;
            from = LocalDate.of(y, 1, 1);
            to = LocalDate.of(y, 12, 31);
        } else if (question.contains("今年")) {
            int y = today.getYear();
            from = LocalDate.of(y, 1, 1);
            to = LocalDate.of(y, 12, 31);
        } else {
            YearMonth ym = YearMonth.from(today);
            from = ym.atDay(1);
            to = ym.atEndOfMonth();
        }
        return new ResolvedQuery(from, to, matchCategoryLocally(question, cats));
    }

    /** 本地类别匹配：问题文本与类别名称互相包含（优先「问题包含完整类别名」） */
    private static String matchCategoryLocally(String question, List<LedgerCategory> cats) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) return null;
        LedgerCategory direct = null;
        LedgerCategory reverse = null;
        for (LedgerCategory c : cats) {
            String name = c.getName();
            if (name == null || name.isBlank()) continue;
            if (q.contains(name)) {
                if (direct == null || name.length() > direct.getName().length()) direct = c;
            } else if (q.length() >= 2 && name.contains(q)) {
                if (reverse == null || name.length() < reverse.getName().length()) reverse = c;
            }
        }
        LedgerCategory best = direct != null ? direct : reverse;
        return best == null ? null : best.getCode();
    }

    private String askByLlm(String question, LocalDate from, LocalDate to,
                            LedgerStatsResponse stats, LedgerCategory focusCat) {
        if (!llmService.isEnabled()) return null;
        String system = """
            你是一个记账分析助手。请根据下面提供的统计数据，用 2~4 句简洁的中文回答用户的问题。
            要求：
            1. 只能使用下面给出的数字，严禁编造、推算或补充任何未提供的数字；
            2. 如果「重点类别」有数据，必须说明该类别的金额与笔数；
            3. 若统计区间内没有任何记录，直接说明该区间没有记录；
            4. 直接给结论，不要 markdown 标题，不要输出 <think> 标签。
            """;
        StringBuilder sb = new StringBuilder();
        sb.append("统计区间：").append(from).append(" 至 ").append(to).append("\n");
        sb.append("总笔数：").append(stats.count()).append("\n");
        sb.append("总收入：¥").append(plain(stats.totalIncome())).append("\n");
        sb.append("总支出：¥").append(plain(stats.totalExpense())).append("\n");
        sb.append("结余：¥").append(plain(stats.balance())).append("\n");
        List<LedgerStatsResponse.ByCategory> expenseCats = expenseCategories(stats);
        sb.append("支出前 ").append(TOP_N).append(" 类别：\n");
        if (expenseCats.isEmpty()) {
            sb.append("- （无）\n");
        } else {
            for (int i = 0; i < Math.min(TOP_N, expenseCats.size()); i++) {
                LedgerStatsResponse.ByCategory c = expenseCats.get(i);
                sb.append("- ").append(c.name()).append("（").append(c.code()).append("）：¥")
                    .append(plain(c.amount())).append("，占 ").append(plain(c.percent())).append("%，")
                    .append(c.count()).append(" 笔\n");
            }
        }
        if (focusCat != null) {
            LedgerStatsResponse.ByCategory hit = findCategory(stats, focusCat.getCode());
            sb.append("重点类别（用户问到）：").append(focusCat.getName())
                .append("（").append(focusCat.getCode()).append("）：");
            if (hit == null) {
                sb.append("该区间内没有记录\n");
            } else {
                sb.append("¥").append(plain(hit.amount()))
                    .append("，占 ").append(plain(hit.percent())).append("%，")
                    .append(hit.count()).append(" 笔\n");
            }
        }
        sb.append("用户问题：").append(question);
        try {
            String content = llmService.complete(system, sb.toString());
            if (content == null) return null;
            String cleaned = stripThink(content).trim();
            return cleaned.isEmpty() ? null : cleaned;
        } catch (BusinessException e) {
            log.warn("问账：LLM 生成回答失败，改用模板: {}", e.getMessage());
            return null;
        }
    }

    private static String askByTemplate(LocalDate from, LocalDate to,
                                        LedgerStatsResponse stats, LedgerCategory focusCat) {
        String range = from + " 至 " + to;
        if (stats.count() <= 0) {
            String base = range + " 没有记账记录。";
            return focusCat == null ? base : base + "其中没有 " + focusCat.getName() + " 类别的记录。";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(range).append(" 共 ").append(stats.count()).append(" 笔，支出 ¥")
            .append(plain(stats.totalExpense())).append("，收入 ¥").append(plain(stats.totalIncome()));
        List<LedgerStatsResponse.ByCategory> expenseCats = expenseCategories(stats);
        if (!expenseCats.isEmpty()) {
            LedgerStatsResponse.ByCategory top = expenseCats.get(0);
            sb.append("；支出最多的是 ").append(top.name()).append(" ¥").append(plain(top.amount()))
                .append("（").append(plain(top.percent())).append("%）");
        }
        sb.append("。");
        if (focusCat != null) {
            LedgerStatsResponse.ByCategory hit = findCategory(stats, focusCat.getCode());
            if (hit == null) {
                sb.append("区间内没有 ").append(focusCat.getName()).append(" 类别的记录。");
            } else {
                sb.append(focusCat.getName()).append(" 共 ¥").append(plain(hit.amount()))
                    .append("，").append(hit.count()).append(" 笔（占 ")
                    .append(plain(hit.percent())).append("%）。");
            }
        }
        return sb.toString();
    }

    // ==================== 4.3 周报 / 月报 ====================

    /**
     * 周报 / 月报：weekly = 所在周周一到周日；monthly = 当月 1 号到月末。
     */
    public LedgerReportResponse report(Long userId, String period, LocalDate date) {
        String p = period == null ? "" : period.trim().toLowerCase();
        if (!"weekly".equals(p) && !"monthly".equals(p)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "period 只能是 weekly 或 monthly");
        }
        LocalDate base = date == null ? LocalDate.now() : date;
        LocalDate from;
        LocalDate to;
        String title;
        if ("monthly".equals(p)) {
            YearMonth ym = YearMonth.from(base);
            from = ym.atDay(1);
            to = ym.atEndOfMonth();
            title = ym.getYear() + "年" + ym.getMonthValue() + "月月报";
        } else {
            from = base.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            to = from.plusDays(6);
            title = from + " ~ " + to + " 周报";
        }

        LedgerStatsResponse stats = statsService.stats(userId, from, to, null);
        BigDecimal totalIncome = stats.totalIncome() == null ? BigDecimal.ZERO : stats.totalIncome();
        BigDecimal totalExpense = stats.totalExpense() == null ? BigDecimal.ZERO : stats.totalExpense();
        BigDecimal balance = totalIncome.subtract(totalExpense);
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        BigDecimal avgExpensePerDay = days > 0
            ? totalExpense.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        List<LedgerStatsResponse.ByCategory> expenseCats = expenseCategories(stats);
        List<LedgerReportResponse.TopCategory> topCategories = new ArrayList<>();
        for (int i = 0; i < Math.min(TOP_N, expenseCats.size()); i++) {
            LedgerStatsResponse.ByCategory c = expenseCats.get(i);
            topCategories.add(new LedgerReportResponse.TopCategory(
                c.code(), c.name(), c.icon() == null ? "" : c.icon(),
                c.amount() == null ? BigDecimal.ZERO : c.amount(),
                c.percent() == null ? BigDecimal.ZERO : c.percent(),
                c.count()
            ));
        }

        String narrative = narrativeByLlm(title, from, to, stats.count(),
            totalIncome, totalExpense, balance, avgExpensePerDay, topCategories);
        if (narrative == null || narrative.isBlank()) {
            narrative = narrativeByTemplate(stats.count(), totalIncome, totalExpense,
                avgExpensePerDay, topCategories);
        }

        return new LedgerReportResponse(
            p, from.toString(), to.toString(), title,
            totalIncome, totalExpense, balance, stats.count(), avgExpensePerDay,
            topCategories, narrative, Instant.now().toString()
        );
    }

    private String narrativeByLlm(String title, LocalDate from, LocalDate to, int count,
                                  BigDecimal totalIncome, BigDecimal totalExpense, BigDecimal balance,
                                  BigDecimal avgExpensePerDay,
                                  List<LedgerReportResponse.TopCategory> topCategories) {
        if (!llmService.isEnabled()) return null;
        String system = """
            你是一个记账分析助手。请根据下面提供的报表数据，用 3~5 句简洁的中文写一段总结。
            要求：
            1. 只能使用下面给出的数字，严禁编造、推算或补充任何未提供的数字；
            2. 可以点出支出最多的类别、收支结构和日均支出；
            3. 若没有记录，直接说明本期没有记账记录；
            4. 不要 markdown 标题，不要输出 <think> 标签。
            """;
        StringBuilder sb = new StringBuilder();
        sb.append("报表：").append(title).append("\n");
        sb.append("统计区间：").append(from).append(" 至 ").append(to).append("\n");
        sb.append("总笔数：").append(count).append("\n");
        sb.append("总收入：¥").append(plain(totalIncome)).append("\n");
        sb.append("总支出：¥").append(plain(totalExpense)).append("\n");
        sb.append("结余：¥").append(plain(balance)).append("\n");
        sb.append("日均支出：¥").append(plain(avgExpensePerDay)).append("\n");
        sb.append("支出前 ").append(TOP_N).append(" 类别：\n");
        if (topCategories.isEmpty()) {
            sb.append("- （无）\n");
        } else {
            for (int i = 0; i < topCategories.size(); i++) {
                LedgerReportResponse.TopCategory c = topCategories.get(i);
                sb.append("- ").append(c.name()).append("（").append(c.code()).append("）：¥")
                    .append(plain(c.amount())).append("，占 ").append(plain(c.percent())).append("%，")
                    .append(c.count()).append(" 笔\n");
            }
        }
        try {
            String content = llmService.complete(system, sb.toString());
            if (content == null) return null;
            String cleaned = stripThink(content).trim();
            return cleaned.isEmpty() ? null : cleaned;
        } catch (BusinessException e) {
            log.warn("报表：LLM 生成总结失败，改用模板: {}", e.getMessage());
            return null;
        }
    }

    private static String narrativeByTemplate(int count, BigDecimal totalIncome, BigDecimal totalExpense,
                                              BigDecimal avgExpensePerDay,
                                              List<LedgerReportResponse.TopCategory> topCategories) {
        if (count <= 0) return "本期没有记账记录。";
        StringBuilder sb = new StringBuilder();
        sb.append("本期共 ").append(count).append(" 笔，支出 ¥").append(plain(totalExpense))
            .append("，收入 ¥").append(plain(totalIncome))
            .append("，日均支出 ¥").append(plain(avgExpensePerDay));
        if (!topCategories.isEmpty()) {
            LedgerReportResponse.TopCategory top = topCategories.get(0);
            sb.append("；支出最多的类别是 ").append(top.name()).append("（¥").append(plain(top.amount()))
                .append("，占 ").append(plain(top.percent())).append("%）");
        }
        sb.append("。");
        return sb.toString();
    }

    // ==================== 内部工具 ====================

    /** 支出类别：按金额降序（byCategory 已含全部类别的 amount/percent/count，直接取） */
    private static List<LedgerStatsResponse.ByCategory> expenseCategories(LedgerStatsResponse stats) {
        List<LedgerStatsResponse.ByCategory> list = new ArrayList<>();
        if (stats.byCategory() != null) {
            for (LedgerStatsResponse.ByCategory c : stats.byCategory()) {
                if (LedgerConstants.KIND_EXPENSE.equals(c.kind())) list.add(c);
            }
        }
        list.sort((a, b) -> amountOf(b).compareTo(amountOf(a)));
        return list;
    }

    private static BigDecimal amountOf(LedgerStatsResponse.ByCategory c) {
        return c.amount() == null ? BigDecimal.ZERO : c.amount();
    }

    private static LedgerStatsResponse.ByCategory findCategory(LedgerStatsResponse stats, String code) {
        if (stats.byCategory() == null || code == null) return null;
        for (LedgerStatsResponse.ByCategory c : stats.byCategory()) {
            if (code.equalsIgnoreCase(c.code())) return c;
        }
        return null;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "0" : value.toPlainString();
    }

    private static String preview(String text) {
        if (text == null) return "";
        return text.length() <= OCR_PREVIEW_LEN ? text : text.substring(0, OCR_PREVIEW_LEN);
    }

    private static String weekdayLabel(LocalDate date) {
        String[] names = {"一", "二", "三", "四", "五", "六", "日"};
        return "星期" + names[date.getDayOfWeek().getValue() - 1];
    }

    private static String stripThink(String content) {
        if (content == null) return "";
        return content.replaceAll("(?s)<think>.*?</think>", "");
    }

    /** 从模型输出里抠出 JSON 对象（去 markdown 代码块 / think 块 / 前后说明文字） */
    private static String stripToJsonObject(String content) {
        if (content == null) return null;
        String s = content.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(nl + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
            s = s.trim();
        }
        s = s.replaceAll("(?s)<think>.*?</think>", "").trim();
        int first = s.indexOf('{');
        int last = s.lastIndexOf('}');
        if (first < 0 || last <= first) return null;
        return s.substring(first, last + 1);
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        if (t.length() > 10) t = t.substring(0, 10);
        try {
            return LocalDate.parse(t);
        } catch (Exception e) {
            return null;
        }
    }

    private static String textField(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return "";
        String s = v.asText();
        return s == null ? "" : s.trim();
    }

    /** 解析出的查询范围（LLM 与本地兜底共用） */
    private record ResolvedQuery(LocalDate from, LocalDate to, String categoryCode) {}
}
