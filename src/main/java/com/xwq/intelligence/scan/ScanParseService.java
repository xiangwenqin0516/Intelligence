package com.xwq.intelligence.scan;

import com.xwq.intelligence.scan.dto.ScanParseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 扫码内容解析（F6）—— 纯函数，不落库。
 * <p>识别顺序：WIFI → URL → 银行卡（Luhn 校验）→ 快递单号 → 纯文本。</p>
 * <p>银行卡必须通过 Luhn 校验才认定；13~19 位数字但 Luhn 不通过时按「快递单号 / 普通数字串」处理，
 * 不做「看起来像卡号就是卡号」的猜测。</p>
 */
@Slf4j
@Service
public class ScanParseService {

    /** 银行卡：13~19 位纯数字（还要过 Luhn） */
    private static final Pattern BANK_CARD = Pattern.compile("^[0-9]{13,19}$");
    /** 快递单号：10~30 位纯数字 */
    private static final Pattern EXPRESS_DIGITS = Pattern.compile("^[0-9]{10,30}$");
    /** 快递单号：带承运商前缀的字母数字串 */
    private static final Pattern EXPRESS_PREFIXED =
        Pattern.compile("^(YTO|SF|JD|YT|ZTO|EMS|YD)[A-Za-z0-9]+$");

    /** 建议动作 */
    private static final String ACTION_VAULT_ITEM = "VAULT_ITEM";
    private static final String ACTION_DOC_CARD = "DOC_CARD";
    private static final String ACTION_COPY = "COPY";

    /** 类型 */
    private static final String TYPE_WIFI = "WIFI";
    private static final String TYPE_URL = "URL";
    private static final String TYPE_BANK_CARD = "BANK_CARD";
    private static final String TYPE_EXPRESS = "EXPRESS";
    private static final String TYPE_TEXT = "TEXT";

    /** 承运商前缀 → 承运商名称 */
    private static final Map<String, String> CARRIERS = Map.of(
        "SF", "顺丰速运",
        "JD", "京东物流",
        "YT", "圆通速递",
        "YTO", "圆通速递",
        "ZTO", "中通快递",
        "EMS", "中国邮政EMS",
        "YD", "韵达快递"
    );

    /** TEXT 场景的标题最长长度 */
    private static final int TEXT_TITLE_MAX = 50;

    /**
     * 解析扫码内容。
     *
     * @param content 原始扫码文本
     * @return 解析结果（纯函数，不写库）
     */
    public ScanParseResponse parse(String content) {
        if (content == null) {
            throw new IllegalArgumentException("扫码内容不能为空");
        }
        String text = content.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("扫码内容不能为空");
        }

        if (startsWithIgnoreCase(text, "WIFI:")) {
            return parseWifi(text);
        }
        if (startsWithIgnoreCase(text, "http://") || startsWithIgnoreCase(text, "https://")) {
            return parseUrl(text);
        }
        if (BANK_CARD.matcher(text).matches() && luhnValid(text)) {
            return parseBankCard(text);
        }
        if (EXPRESS_DIGITS.matcher(text).matches() || EXPRESS_PREFIXED.matcher(text).matches()) {
            return parseExpress(text);
        }
        return parseText(text);
    }

    /** Luhn 校验（从右往左，每隔一位翻倍） */
    static boolean luhnValid(String digits) {
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleDigit) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }

    /** 打码：前 4 后 4，中间固定 4 个星号 */
    static String maskCard(String number) {
        if (number == null || number.length() < 8) {
            return number;
        }
        return number.substring(0, 4) + "****" + number.substring(number.length() - 4);
    }

    // ---------------------------------------------------------------- 分支实现

    /** {@code WIFI:T:WPA;S:ssid;P:password;H:false;;} */
    private ScanParseResponse parseWifi(String content) {
        String body = content.substring("WIFI:".length());
        Map<String, String> fields = new LinkedHashMap<>();
        for (String segment : splitEscaped(body, ';')) {
            int idx = segment.indexOf(':');
            if (idx <= 0) continue;
            String key = segment.substring(0, idx).trim().toUpperCase(Locale.ROOT);
            fields.put(key, unescape(segment.substring(idx + 1)));
        }
        String ssid = fields.getOrDefault("S", "");
        String password = fields.getOrDefault("P", "");
        String encryption = fields.getOrDefault("T", "");
        boolean hidden = "true".equalsIgnoreCase(fields.getOrDefault("H", "false").trim());

        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("ssid", ssid);
        parsed.put("password", password);
        parsed.put("encryption", encryption);
        parsed.put("hidden", hidden);
        return new ScanParseResponse(TYPE_WIFI, ssid, parsed, ACTION_COPY);
    }

    private ScanParseResponse parseUrl(String content) {
        String host = hostOf(content);
        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("url", content);
        parsed.put("host", host);
        return new ScanParseResponse(TYPE_URL, host, parsed, ACTION_VAULT_ITEM);
    }

    private ScanParseResponse parseBankCard(String content) {
        String masked = maskCard(content);
        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("numberMasked", masked);
        parsed.put("length", content.length());
        return new ScanParseResponse(TYPE_BANK_CARD, masked, parsed, ACTION_DOC_CARD);
    }

    private ScanParseResponse parseExpress(String content) {
        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("number", content);
        parsed.put("carrier", carrierOf(content));
        return new ScanParseResponse(TYPE_EXPRESS, content, parsed, ACTION_COPY);
    }

    private ScanParseResponse parseText(String content) {
        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("text", content);
        String title = content.length() > TEXT_TITLE_MAX
            ? content.substring(0, TEXT_TITLE_MAX) : content;
        return new ScanParseResponse(TYPE_TEXT, title, parsed, ACTION_COPY);
    }

    // ---------------------------------------------------------------- 工具方法

    /** 从前缀猜承运商；猜不到返回 null */
    static String carrierOf(String value) {
        if (value == null) return null;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        for (Map.Entry<String, String> e : CARRIERS.entrySet()) {
            if (upper.startsWith(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private static String hostOf(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) {
                return host;
            }
        } catch (Exception ignored) {
            // 落到手工解析
        }
        int idx = url.indexOf("://");
        String rest = idx >= 0 ? url.substring(idx + 3) : url;
        int slash = rest.indexOf('/');
        String hostPart = slash >= 0 ? rest.substring(0, slash) : rest;
        int at = hostPart.lastIndexOf('@');
        if (at >= 0) hostPart = hostPart.substring(at + 1);
        int colon = hostPart.indexOf(':');
        if (colon >= 0) hostPart = hostPart.substring(0, colon);
        return hostPart;
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /** 按分隔符切分，保留 {@code \} 转义（{@code \;} 不算分隔符） */
    private static List<String> splitEscaped(String value, char separator) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (escaped) {
                current.append('\\').append(ch);
                escaped = false;
                continue;
            }
            if (ch == '\\') {
                escaped = true;
                continue;
            }
            if (ch == separator) {
                parts.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(ch);
        }
        if (escaped) {
            current.append('\\');
        }
        parts.add(current.toString());
        return parts;
    }

    /** 反转义：{@code \;} → {@code ;}、{@code \\} → {@code \}、{@code \n} → 换行 */
    private static String unescape(String value) {
        if (value == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                sb.append(next == 'n' ? '\n' : next);
                continue;
            }
            sb.append(ch);
        }
        return sb.toString();
    }
}
