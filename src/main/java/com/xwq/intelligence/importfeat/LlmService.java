package com.xwq.intelligence.importfeat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.importfeat.dto.ImportCandidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * LLM 服务：把用户粘贴的纯文本（手机备忘录、应用设置邮件、便签等）结构化成 ImportCandidate 列表。
 * <p>通过 Spring AI 的 ChatModel 调用 MiniMax（OpenAI 兼容端点）。</p>
 * <p>关闭 LLM 时（app.import.llm.enabled=false 或没配 API key）返回空列表，由调用方走正则兜底。</p>
 */
@Slf4j
@Service
public class LlmService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ChatModel chatModel;

    @Value("${app.import.llm.enabled:false}")
    private boolean enabled;

    public LlmService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 启动时打印一次 LLM 配置状态，便于排查。
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void logStatus() {
        String apiKey = System.getenv("MINIMAX_API_KEY");
        boolean keyPresent = apiKey != null && !apiKey.isBlank();
        if (enabled && keyPresent) {
            log.info("✅ LLM 已启用 (provider=MiniMax OpenAI-compatible)");
        } else if (enabled && !keyPresent) {
            log.warn("⚠️ app.import.llm.enabled=true 但 MINIMAX_API_KEY 未设置，将自动降级到正则");
        } else {
            log.info("ℹ️ LLM 未启用，使用正则解析（精度有限，但完全离线可用）");
        }
    }

    /**
     * 用 LLM 从纯文本里抽取账号密码列表。
     * <p>输入文本可以是：用户直接粘贴的备忘录、从应用设置邮件复制的、便签内容等。</p>
     * @param text 原始文本
     * @param source 来源标识（用于日志和前端展示，例："小米备忘录 2024-01-15"）
     * @return 候选列表，解析失败返回空列表
     */
    public List<ImportCandidate> extractCredentials(String text, String source) {
        if (!enabled) {
            log.debug("LLM 未启用，跳过");
            return List.of();
        }
        if (text == null || text.isBlank()) {
            return List.of();
        }

        String systemPrompt = """
            你是一个密码提取助手。从用户提供的纯文本里识别出所有账号/密码组合。

            文本来源可能是：手机备忘录内容、应用设置邮件、便签、聊天记录、纯文本文件等。
            文本里可能包含中英文混合、emoji、空行分隔、不同格式。

            每组包含 5 个字段：
            - app_name: 应用或网站名（GitHub、微信、淘宝、京东、小米账号、百度网盘...），没有就空字符串
            - username: 用户名/账号/手机号/邮箱
            - password: 密码
            - url: 网址（没有就空字符串）
            - notes: 备注（没有就空字符串）

            识别要点：
            1. 文本里可能用冒号、空格、换行、emoji 分隔字段，要灵活识别
            2. 同一组账号可能跨多行，要根据上下文合并
            3. 没有明确 app_name 时，根据 username/password/url 上下文猜测（例：手机号 138... 可能是小米账号）
            4. 尽可能多提取，宁可多提不可漏提

            **严格只返回 JSON 数组**，不要任何解释、不要 markdown 代码块。形如：
            [{"app_name":"GitHub","username":"xiangwen","password":"abc123","url":"https://github.com","notes":""}]
            """;

        String userPrompt = "用户提供的文本：\n" + text;

        try {
            ChatResponse response = chatModel.call(new Prompt(systemPrompt + "\n\n" + userPrompt));
            String content = response.getResult().getOutput().getText();
            log.debug("LLM 返回: {}", content);
            return parseCandidates(content, source);
        } catch (Exception e) {
            log.warn("LLM 调用失败: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 解析 LLM 返回的 JSON 文本为 ImportCandidate 列表。
     * <p>鲁棒地处理 LLM 输出中常见的"杂质"：</p>
     * <ul>
     *   <li>Markdown 代码块（```json ... ```）</li>
     *   <li>前置说明文字（"以下是提取结果：" 等）</li>
     *   <li>思考标签（&lt;think&gt;...&lt;/think&gt;）</li>
     *   <li>多余的尾部解释（"以上是..."）</li>
     * </ul>
     * <p>策略：定位第一个 <code>[</code> 和最后一个 <code>]</code>，截取中间内容尝试解析。</p>
     */
    private List<ImportCandidate> parseCandidates(String llmOutput, String source) {
        if (llmOutput == null) return List.of();
        String json = llmOutput.trim();

        // 1. 去掉 markdown 代码块包裹
        if (json.startsWith("```")) {
            int firstNewline = json.indexOf('\n');
            if (firstNewline > 0) json = json.substring(firstNewline + 1);
            if (json.endsWith("```")) json = json.substring(0, json.length() - 3);
            json = json.trim();
        }

        // 2. 去掉 <think>...</think> 等思考块
        json = json.replaceAll("(?s)<think>.*?</think>", "").trim();

        // 3. 定位 JSON 数组边界：第一个 [ 到最后一个 ]
        int firstBracket = json.indexOf('[');
        int lastBracket = json.lastIndexOf(']');
        if (firstBracket >= 0 && lastBracket > firstBracket) {
            json = json.substring(firstBracket, lastBracket + 1).trim();
        } else {
            log.warn("LLM 返回中找不到 JSON 数组: {}", json);
            return List.of();
        }

        List<ImportCandidate> result = new ArrayList<>();
        try {
            JsonNode arr = MAPPER.readTree(json);
            if (!arr.isArray()) {
                log.warn("LLM 返回非数组: {}", json);
                return List.of();
            }
            int idx = 0;
            for (JsonNode node : arr) {
                String appName = textOrEmpty(node, "app_name");
                String username = textOrEmpty(node, "username");
                String password = textOrEmpty(node, "password");
                String url = textOrEmpty(node, "url");
                String notes = textOrEmpty(node, "notes");

                // 必须至少有 username 或 password
                if (username.isBlank() && password.isBlank()) continue;
                // 名字完全空的，标个 "未识别"
                if (appName.isBlank()) appName = "未识别";

                result.add(new ImportCandidate(
                    "tmp-" + idx++,
                    appName,
                    username,
                    password,
                    url,
                    notes,
                    0.9,  // LLM 解析默认给高置信度
                    source
                ));
            }
        } catch (Exception e) {
            log.warn("LLM 返回解析失败: {} - 内容: {}", e.getMessage(), json);
        }
        return result;
    }

    private static String textOrEmpty(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return "";
        String s = v.asText();
        return s == null ? "" : s.trim();
    }
}
