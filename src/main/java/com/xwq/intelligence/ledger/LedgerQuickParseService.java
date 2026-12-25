package com.xwq.intelligence.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.importfeat.LlmService;
import com.xwq.intelligence.ledger.dto.LedgerQuickParseResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 粘贴一句话自动记账：把「午饭 32 微信支付」这类文本解析成一条记账流水草稿。
 * <p>优先用 LLM（复用 {@link LlmService#complete}）；LLM 未启用或失败时退回本地关键词规则。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerQuickParseService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern NUMBER = Pattern.compile("(\\d+(?:\\.\\d{1,2})?)");
    /** 中文数字（含「半」），原文里出现这些就认为金额可能写成中文，不做阿拉伯数字比对 */
    private static final String CHINESE_NUMERALS = "零一二三四五六七八九十百千万亿两半";

    /** 关键词 → 类别代码（本地兜底用） */
    private static final Map<String, List<String>> CATEGORY_KEYWORDS = new LinkedHashMap<>();
    static {
        CATEGORY_KEYWORDS.put("FOOD", List.of("饭", "餐", "早", "午", "晚", "吃", "外卖", "咖啡", "奶茶", "零食", "水果", "买菜", "菜"));
        CATEGORY_KEYWORDS.put("TRANSPORT", List.of("打车", "地铁", "公交", "加油", "充电", "高铁", "火车", "机票", "停车", "过路", "滴滴"));
        CATEGORY_KEYWORDS.put("SHOPPING", List.of("买", "购", "淘宝", "京东", "拼多多", "超市", "商场"));
        CATEGORY_KEYWORDS.put("HOME", List.of("房租", "水费", "电费", "燃气", "物业", "宽带"));
        CATEGORY_KEYWORDS.put("HEALTH", List.of("药", "医院", "挂号", "体检", "看病"));
        CATEGORY_KEYWORDS.put("ENTERTAIN", List.of("电影", "游戏", "ktv", "门票", "会员"));
        CATEGORY_KEYWORDS.put("COMM", List.of("话费", "流量", "手机费"));
        CATEGORY_KEYWORDS.put("EDUCATION", List.of("书", "课", "培训", "学费"));
        CATEGORY_KEYWORDS.put("SOCIAL", List.of("份子", "礼物", "请客"));
        CATEGORY_KEYWORDS.put("TRAVEL", List.of("酒店", "旅行", "旅游", "民宿"));
        CATEGORY_KEYWORDS.put("SPORT", List.of("健身", "游泳", "运动", "球"));
        CATEGORY_KEYWORDS.put("SALARY", List.of("工资", "发薪"));
        CATEGORY_KEYWORDS.put("BONUS", List.of("奖金", "年终奖"));
        CATEGORY_KEYWORDS.put("REIMBURSE", List.of("报销"));
        CATEGORY_KEYWORDS.put("RED_PACKET", List.of("红包", "压岁钱"));
        CATEGORY_KEYWORDS.put("REFUND", List.of("退款"));
    }

    private final LlmService llmService;
    private final LedgerCategoryRepository categoryRepository;
    private final LedgerAccountRepository accountRepository;

    /**
     * H2: 不放在事务里 —— 解析过程中会调用外部 LLM（可能耗时数十秒），
     * 放在 {@code @Transactional(readOnly = true)} 里会让数据库连接/事务在整个网络调用期间被占住。
     * 用到 categoryRepository / accountRepository 时各自走各自的只读事务即可。
     */
    public LedgerQuickParseResponse parse(Long userId, String text) {
        String raw = text == null ? "" : text.trim();
        if (raw.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "内容不能为空");
        }
        if (raw.length() > 500) raw = raw.substring(0, 500);

        List<LedgerCategory> cats = categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId);
        List<LedgerAccount> accounts = accountRepository.findByUserIdOrderBySortOrderAscIdAsc(userId);
        if (cats.isEmpty() || accounts.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请先准备好记账本的账户与类别");
        }

        Parsed parsed = null;
        boolean llm = false;
        if (llmService.isEnabled()) {
            try {
                parsed = parseByLlm(raw, cats, accounts);
                if (parsed != null && parsed.amount() != null && parsed.amount().signum() > 0) {
                    llm = true;
                } else {
                    parsed = null;
                }
            } catch (BusinessException e) {
                log.warn("粘贴记账 LLM 解析失败，改用本地规则: {}", e.getMessage());
                parsed = null;
            }
        }
        if (parsed == null) {
            parsed = parseByRegex(raw, cats, accounts);
        }
        if (parsed == null || parsed.amount() == null || parsed.amount().signum() <= 0) {
            throw new BusinessException(ErrorCode.LEDGER_QUICK_PARSE_FAILED, "没识别到金额，换个写法试试（如：午饭 32 微信）");
        }

        LedgerCategory cat = resolveCategory(cats, parsed.categoryCode(), parsed.description(), raw);
        LedgerAccount acc = resolveAccount(accounts, parsed.accountId(), parsed.accountName(), raw);
        String payment = LedgerConstants.isValidPaymentMethod(parsed.paymentMethod())
            ? parsed.paymentMethod()
            : LedgerConstants.paymentMethodForAccountType(acc.getType());
        LocalDate date = parsed.occurredAt();
        if (date == null || date.isAfter(LocalDate.now())) date = LocalDate.now();
        String desc = parsed.description() == null || parsed.description().isBlank()
            ? (raw.length() > 200 ? raw.substring(0, 200) : raw) : parsed.description().trim();
        if (desc.length() > 200) desc = desc.substring(0, 200);

        return new LedgerQuickParseResponse(
            llm, parsed.amount().setScale(2, java.math.RoundingMode.HALF_UP),
            cat.getCode(), cat.getName(), cat.getIcon() == null ? "" : cat.getIcon(),
            acc.getId(), acc.getName(), payment, date, desc,
            parsed.merchant() == null || parsed.merchant().isBlank() ? null : parsed.merchant().trim()
        );
    }

    // ==================== LLM ====================

    private Parsed parseByLlm(String text, List<LedgerCategory> cats, List<LedgerAccount> accounts) {
        StringBuilder catLines = new StringBuilder();
        for (LedgerCategory c : cats) {
            catLines.append(c.getCode()).append(": ").append(c.getName())
                .append(" [").append(LedgerConstants.KIND_INCOME.equals(c.getKind()) ? "收入" : "支出").append("]\n");
        }
        StringBuilder accLines = new StringBuilder();
        for (LedgerAccount a : accounts) {
            accLines.append(a.getId()).append(": ").append(a.getName())
                .append(" (").append(a.getType()).append(")").append(a.isArchived() ? " 已归档" : "").append("\n");
        }
        String systemPrompt = """
            你是一个记账助手。把用户的一句消费或收入描述解析成一条记账流水的字段。
            今天是 %s。

            可用类别（code: 名称 [收支]）：
            %s
            可用账户（id: 名称 类型）：
            %s
            支付方式只能是：CASH（现金）、WECHAT（微信）、ALIPAY（支付宝）、CARD（银行卡/信用卡）、OTHER（其他）。

            严格只返回一个 JSON 对象，不要任何解释、不要 markdown 代码块。字段：
            {"amount": 数字(文本里没有明确金额时返回 0，绝不要编造金额), "category_code": "上面列表里最合适的类别 code", "account_id": 数字(上面列表里最合适的账户 id), "payment_method": "CASH|WECHAT|ALIPAY|CARD|OTHER", "date": "YYYY-MM-DD(没说就今天)", "description": "简短摘要，<=20字", "merchant": "商户名，没有就空字符串"}
            """.formatted(LocalDate.now(), catLines, accLines);

        String content = llmService.complete(systemPrompt, "用户输入：" + text);
        if (content == null) return null;
        String json = stripToJsonObject(content);
        if (json == null) return null;
        try {
            JsonNode node = MAPPER.readTree(json);
            if (!node.isObject()) return null;

            BigDecimal amount = null;
            JsonNode amt = node.get("amount");
            if (amt != null && !amt.isNull()) {
                String s = amt.asText().replace("¥", "").replace("￥", "").replace(",", "").trim();
                try {
                    amount = new BigDecimal(s);
                } catch (Exception ignored) {
                    amount = null;
                }
            }
            if (amount == null || amount.signum() <= 0) return null;
            // 模型有时会给没写金额的文本硬造一个金额（如 0.01）：
            // 金额必须在原文里能找到（阿拉伯数字或中文数字），否则当作没解析出来，交给本地规则兜底
            if (!amountAppearsInText(amount, text)) {
                log.warn("LLM 返回的金额 {} 在原文里找不到，忽略并改用本地规则", amount.toPlainString());
                return null;
            }

            String categoryCode = textField(node, "category_code").toUpperCase();
            Long accountId = null;
            JsonNode acc = node.get("account_id");
            if (acc != null && !acc.isNull()) {
                try {
                    accountId = acc.asLong();
                } catch (Exception ignored) {
                    accountId = null;
                }
            }
            String payment = textField(node, "payment_method").toUpperCase();
            String dateStr = textField(node, "date");
            LocalDate date = null;
            if (!dateStr.isBlank()) {
                try {
                    date = LocalDate.parse(dateStr.length() > 10 ? dateStr.substring(0, 10) : dateStr);
                } catch (Exception ignored) {
                    date = null;
                }
            }
            return new Parsed(amount, categoryCode, accountId, textField(node, "account_name"),
                payment, date, textField(node, "description"), textField(node, "merchant"));
        } catch (Exception e) {
            log.warn("LLM 记账解析结果无法解析: {}", e.getMessage());
            return null;
        }
    }

    /** 金额是否能在原文里找到（阿拉伯数字形式，或原文用了中文数字） */
    private static boolean amountAppearsInText(BigDecimal amount, String text) {
        if (amount == null || text == null || text.isEmpty()) return false;
        String plain = amount.stripTrailingZeros().toPlainString();
        if (text.contains(plain)) return true;
        String intPart = amount.setScale(0, java.math.RoundingMode.DOWN).toPlainString();
        if (!"0".equals(intPart) && text.contains(intPart)) return true;
        // 中文数字（一百、三十五、半…）无法字符串比对，直接放行
        for (int i = 0; i < CHINESE_NUMERALS.length(); i++) {
            if (text.indexOf(CHINESE_NUMERALS.charAt(i)) >= 0) return true;
        }
        return false;
    }

    private String stripToJsonObject(String content) {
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

    private static String textField(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return "";
        String s = v.asText();
        return s == null ? "" : s.trim();
    }

    // ==================== 本地关键词规则兜底 ====================

    private Parsed parseByRegex(String text, List<LedgerCategory> cats, List<LedgerAccount> accounts) {
        BigDecimal amount = extractAmount(text);
        if (amount == null || amount.signum() <= 0) return null;

        String lower = text.toLowerCase();
        String categoryCode = "";
        for (Map.Entry<String, List<String>> e : CATEGORY_KEYWORDS.entrySet()) {
            for (String kw : e.getValue()) {
                if (lower.contains(kw.toLowerCase())) {
                    categoryCode = e.getKey();
                    break;
                }
            }
            if (!categoryCode.isEmpty()) break;
        }
        Long accountId = null;
        if (lower.contains("微信")) accountId = findAccountId(accounts, "WECHAT", "微信");
        else if (lower.contains("支付宝")) accountId = findAccountId(accounts, "ALIPAY", "支付宝");
        else if (lower.contains("现金")) accountId = findAccountId(accounts, "CASH", "现金");
        else if (lower.contains("信用卡")) accountId = findAccountId(accounts, "CREDIT_CARD", "信用卡");
        else if (lower.contains("银行卡") || lower.contains("刷卡")) accountId = findAccountId(accounts, "BANK_CARD", "银行卡");

        String payment = "";
        if (lower.contains("微信")) payment = LedgerConstants.PAY_WECHAT;
        else if (lower.contains("支付宝")) payment = LedgerConstants.PAY_ALIPAY;
        else if (lower.contains("现金")) payment = LedgerConstants.PAY_CASH;
        else if (lower.contains("刷卡") || lower.contains("银行卡") || lower.contains("信用卡")) payment = LedgerConstants.PAY_CARD;

        return new Parsed(amount, categoryCode, accountId, null, payment, LocalDate.now(),
            text.length() > 200 ? text.substring(0, 200) : text, null);
    }

    /** 取最后一个「像金额」的数字（避免把「12月24日」里的 12 当金额） */
    private BigDecimal extractAmount(String text) {
        Matcher m = NUMBER.matcher(text);
        BigDecimal last = null;
        while (m.find()) {
            String num = m.group(1);
            int end = m.end();
            char next = end < text.length() ? text.charAt(end) : ' ';
            if (next == '月' || next == '日' || next == '号' || next == '点' || next == '年') continue;
            try {
                BigDecimal v = new BigDecimal(num);
                if (v.signum() > 0) last = v;
            } catch (Exception ignored) {
                // skip
            }
        }
        return last;
    }

    private Long findAccountId(List<LedgerAccount> accounts, String type, String nameKeyword) {
        for (LedgerAccount a : accounts) {
            if (!a.isArchived() && type.equals(a.getType())) return a.getId();
        }
        for (LedgerAccount a : accounts) {
            if (!a.isArchived() && a.getName() != null && a.getName().contains(nameKeyword)) return a.getId();
        }
        return null;
    }

    // ==================== 解析结果落地到用户数据 ====================

    private LedgerCategory resolveCategory(List<LedgerCategory> cats, String code, String description, String raw) {
        if (code != null && !code.isBlank()) {
            for (LedgerCategory c : cats) {
                if (c.getCode().equalsIgnoreCase(code)) return c;
            }
            for (LedgerCategory c : cats) {
                if (c.getName() != null && c.getName().equals(code)) return c;
            }
        }
        String probe = ((description == null ? "" : description) + " " + raw).toLowerCase();
        for (Map.Entry<String, List<String>> e : CATEGORY_KEYWORDS.entrySet()) {
            for (String kw : e.getValue()) {
                if (probe.contains(kw.toLowerCase())) {
                    for (LedgerCategory c : cats) {
                        if (c.getCode().equalsIgnoreCase(e.getKey())) return c;
                    }
                }
            }
        }
        // 兜底：支出类的「其他」，再不行取第一个支出类别，再不行第一个类别
        for (LedgerCategory c : cats) {
            if ("OTHER_EXP".equals(c.getCode())) return c;
        }
        for (LedgerCategory c : cats) {
            if (LedgerConstants.KIND_EXPENSE.equals(c.getKind())) return c;
        }
        return cats.get(0);
    }

    private LedgerAccount resolveAccount(List<LedgerAccount> accounts, Long accountId, String accountName, String raw) {
        if (accountId != null) {
            for (LedgerAccount a : accounts) {
                if (a.getId().equals(accountId) && !a.isArchived()) return a;
            }
        }
        if (accountName != null && !accountName.isBlank()) {
            for (LedgerAccount a : accounts) {
                if (!a.isArchived() && a.getName() != null && a.getName().contains(accountName.trim())) return a;
            }
        }
        String lower = raw.toLowerCase();
        if (lower.contains("微信")) {
            Long id = findAccountId(accounts, "WECHAT", "微信");
            if (id != null) return byId(accounts, id);
        }
        if (lower.contains("支付宝")) {
            Long id = findAccountId(accounts, "ALIPAY", "支付宝");
            if (id != null) return byId(accounts, id);
        }
        for (LedgerAccount a : accounts) {
            if (!a.isArchived()) return a;
        }
        return accounts.get(0);
    }

    private static LedgerAccount byId(List<LedgerAccount> accounts, Long id) {
        for (LedgerAccount a : accounts) {
            if (a.getId().equals(id)) return a;
        }
        return accounts.get(0);
    }

    /** 解析中间结果（LLM 与本地规则共用） */
    private record Parsed(
        BigDecimal amount,
        String categoryCode,
        Long accountId,
        String accountName,
        String paymentMethod,
        LocalDate occurredAt,
        String description,
        String merchant
    ) {}
}
