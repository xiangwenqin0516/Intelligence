package com.xwq.intelligence.importfeat;

import com.xwq.intelligence.importfeat.dto.ImportCandidate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正则兜底解析：LLM 不可用时用，识别纯文本格式的备忘录。
 * <p>支持识别以下模式：</p>
 * <ul>
 *   <li>每组用空行分隔</li>
 *   <li>用户名: xxx / 账号: xxx / user: xxx / username: xxx</li>
 *   <li>密码: xxx / password: xxx / pass: xxx / 密码: xxx</li>
 *   <li>网址: xxx / url: xxx</li>
 *   <li>第一行如果没有标签，可能是 app name</li>
 * </ul>
 * <p>精度有限，60-70% 准确率，只用于完全离线场景。</p>
 */
@Component
public class RegexParser {

    private static final Pattern P_USERNAME = Pattern.compile(
        "(?:用户名|账号|user(?:name)?|login|登录)\\s*[:：]\\s*(.+)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern P_PASSWORD = Pattern.compile(
        "(?:密码|pass(?:word)?|pwd|密码是|密码为)\\s*[:：]\\s*(.+)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern P_URL = Pattern.compile(
        "(?:网址|url|地址|网站|link)\\s*[:：]\\s*(.+)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern P_NOTES = Pattern.compile(
        "(?:备注|note|说明)\\s*[:：]\\s*(.+)",
        Pattern.CASE_INSENSITIVE
    );

    public List<ImportCandidate> parse(String text, String source) {
        if (text == null || text.isBlank()) return List.of();
        // 按空行（>=2 个换行）分组
        String[] blocks = text.split("\\n\\s*\\n");
        List<ImportCandidate> result = new ArrayList<>();
        int idx = 0;
        for (String block : blocks) {
            ImportCandidate c = parseBlock(block.trim(), source, idx);
            if (c != null) {
                result.add(c);
                idx++;
            }
        }
        return result;
    }

    private ImportCandidate parseBlock(String block, String source, int idx) {
        if (block.isBlank()) return null;
        String[] lines = block.split("\\n");
        String appName = "";
        String username = "";
        String password = "";
        String url = "";
        String notes = "";
        boolean foundUser = false;
        boolean foundPass = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;

            Matcher m;
            if ((m = P_USERNAME.matcher(line)).find()) {
                username = m.group(1).trim();
                foundUser = true;
            } else if ((m = P_PASSWORD.matcher(line)).find()) {
                password = m.group(1).trim();
                foundPass = true;
            } else if ((m = P_URL.matcher(line)).find()) {
                url = m.group(1).trim();
            } else if ((m = P_NOTES.matcher(line)).find()) {
                notes = m.group(1).trim();
            } else if (i == 0) {
                // 第一行没有标签 → 可能是应用名
                appName = line;
            }
        }

        // 必须至少有 username 或 password 才算有效
        if (!foundUser && !foundPass) return null;
        if (appName.isBlank()) appName = "未识别";

        return new ImportCandidate(
            "tmp-" + idx,
            appName,
            username,
            password,
            url,
            notes,
            foundPass && foundUser ? 0.7 : 0.4,  // 不完整匹配，置信度低
            source
        );
    }
}
