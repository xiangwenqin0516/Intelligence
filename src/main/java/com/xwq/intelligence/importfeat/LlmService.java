package com.xwq.intelligence.importfeat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.importfeat.dto.ImportCandidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * LLM 服务：把用户粘贴的纯文本（手机备忘录、应用设置邮件、便签等）结构化成 ImportCandidate 列表。
 * <p>通过 Spring AI 的 ChatModel 调用 MiniMax（OpenAI 兼容端点）。</p>
 * <p>关闭 LLM 时（app.import.llm.enabled=false 或没配 API key）返回空列表，由调用方走正则兜底。</p>
 * <p><b>模型调用失败时会抛 {@link BusinessException}</b>，而不是静默返回空列表 ——
 * 否则调用方会退到正则兜底，最终给用户一个「没有识别到账号密码」的误导性提示，
 * 把真正的错误（API key 无效、额度耗尽、超时…）藏起来。</p>
 */
@Slf4j
@Service
public class LlmService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ChatModel chatModel;

    @Value("${app.import.llm.enabled:false}")
    private boolean enabled;

    /** 视觉 OCR 直连 OpenAI 兼容端点所用的配置（密钥只在请求头里使用，绝不打印） */
    @Value("${spring.ai.openai.base-url:https://api.minimaxi.com/v1}")
    private String openaiBaseUrl;

    @Value("${spring.ai.openai.api-key:}")
    private String openaiApiKey;

    @Value("${spring.ai.openai.chat.options.model:MiniMax-M3}")
    private String openaiModel;

    /** H2: 文本模型调用超时（秒）。此前配置存在但从未生效，模型卡住会一直占用请求线程 */
    @Value("${app.import.llm.timeout-seconds:30}")
    private long timeoutSeconds;

    /** 后台守护线程池：给文本模型调用加超时上限（future.get(timeout)） */
    private static final java.util.concurrent.ExecutorService LLM_CALL_EXECUTOR =
        java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "llm-call");
            t.setDaemon(true);
            return t;
        });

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
        // M16: 用 Spring 注入后的属性判断（环境变量 / .env 都可以），不再只看 OS 环境变量导致假告警
        boolean keyPresent = openaiApiKey != null && !openaiApiKey.isBlank();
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
     * @return 候选列表；LLM 正常返回但没解析出内容时返回空列表
     * @throws BusinessException 模型调用失败（code=LLM_CALL_FAILED），message 里带模型返回的原始错误信息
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

        String content = complete(systemPrompt, userPrompt);
        if (content == null) return List.of();
        log.debug("LLM 返回: {}", redactPasswords(content));
        return parseCandidates(content, source);
    }

    /**
     * 通用的一次模型调用：把 systemPrompt 与 userPrompt 拼成一次对话并返回模型文本。
     * <p>LLM 未启用时返回 {@code null}；模型报错抛 {@link BusinessException}（code=LLM_CALL_FAILED）。</p>
     */
    public String complete(String systemPrompt, String userPrompt) {
        if (!enabled) {
            log.debug("LLM 未启用，跳过");
            return null;
        }
        try {
            ChatResponse response = callWithTimeout(systemPrompt + "\n\n" + userPrompt);
            String content = readText(response);

            // MiniMax 有时用 HTTP 200 + base_resp.status_code 表达失败，这里单独识别
            String embedded = detectErrorInContent(content);
            if (embedded != null) {
                log.warn("LLM 返回错误内容: {}", embedded);
                throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + embedded);
            }
            return content;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            String detail = extractModelError(e);
            log.warn("LLM 调用失败: {}", detail, e);
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + detail, e);
        }
    }

    /**
     * 带超时的文本模型调用（H2）。超时抛出 {@link BusinessException}（LLM_CALL_FAILED）。
     */
    private ChatResponse callWithTimeout(String fullPrompt) throws Exception {
        long timeout = timeoutSeconds > 0 ? timeoutSeconds : 30;
        java.util.concurrent.Future<ChatResponse> future =
            LLM_CALL_EXECUTOR.submit(() -> chatModel.call(new Prompt(fullPrompt)));
        try {
            return future.get(timeout, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            future.cancel(true);
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED,
                "模型调用失败：请求超时（" + timeout + " 秒）");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：请求被中断");
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) throw re;
            if (cause instanceof Exception ce) throw ce;
            throw new RuntimeException(cause);
        }
    }

    /**
     * 图片 OCR：把图片里的所有文字按原样逐行转写出来。
     *
     * <p>与 {@link #complete} 不同，这里直接用 {@link HttpClient} 向
     * {@code ${spring.ai.openai.base-url}/chat/completions} 发多模态请求（Spring AI 的
     * ChatModel 默认是纯文本调用）。模型返回里的 {@code <think>...</think>} 思考块会被剥掉。</p>
     *
     * @param imageBytes 图片字节
     * @param mimeType   图片 MIME（如 image/png、image/jpeg）
     * @return 识别出的纯文本（非空）
     * @throws BusinessException 未启用/无密钥/调用失败/返回为空（code=LLM_CALL_FAILED）
     */
    public String visionOcr(byte[] imageBytes, String mimeType) {
        if (!enabled || openaiApiKey == null || openaiApiKey.isBlank()) {
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "LLM 未启用，无法识别图片");
        }
        if (imageBytes == null || imageBytes.length == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片内容为空");
        }
        String mime = (mimeType == null || mimeType.isBlank()) ? "image/png" : mimeType.trim();

        String body;
        try {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("model", openaiModel);
            ArrayNode messages = root.putArray("messages");
            ObjectNode msg = messages.addObject();
            msg.put("role", "user");
            ArrayNode content = msg.putArray("content");
            ObjectNode textPart = content.addObject();
            textPart.put("type", "text");
            textPart.put("text", "请把图片中的所有文字按原样逐行转写出来，不要解释，不要加任何前后缀。");
            ObjectNode imagePart = content.addObject();
            imagePart.put("type", "image_url");
            imagePart.putObject("image_url")
                .put("url", "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(imageBytes));
            root.put("max_tokens", 1024);
            body = MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：无法构造请求体", e);
        }

        String url = baseUrlOrDefault() + "/chat/completions";
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + openaiApiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + safeDetail(e.getMessage()), e);
        }

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String raw = response.body();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = extractFromJsonBody(raw);
                if (detail == null || detail.isBlank()) detail = "HTTP " + response.statusCode();
                log.warn("视觉模型调用失败: HTTP {}", response.statusCode());
                throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + safeDetail(detail));
            }
            JsonNode root;
            try {
                root = MAPPER.readTree(raw == null ? "" : raw);
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：响应不是合法 JSON");
            }
            if (root == null) {
                throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：模型没有返回内容");
            }
            if (root.has("error") || root.has("base_resp")) {
                String err = readErrorMessage(root);
                if (err != null && !err.isBlank()) {
                    log.warn("视觉模型返回错误: {}", err);
                    throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + safeDetail(err));
                }
            }
            String content = extractChoiceContent(root);
            String cleaned = content == null ? "" : content.replaceAll("(?s)<think>.*?</think>", "").trim();
            if (cleaned.isEmpty()) {
                throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：模型返回了空内容");
            }
            return cleaned;
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：请求被中断", e);
        } catch (Exception e) {
            log.warn("视觉模型调用异常: {}", safeDetail(e.getMessage()));
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：" + safeDetail(e.getMessage()), e);
        }
    }

    /** 取 choices[0].message.content（兼容 content 为字符串或文本分片数组两种形态） */
    private static String extractChoiceContent(JsonNode root) {
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.size() == 0) return null;
        JsonNode content = choices.path(0).path("message").path("content");
        if (content.isMissingNode() || content.isNull()) return null;
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
                String t = textOrNull(part.isObject() ? part.get("text") : part);
                if (t != null) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(t);
                }
            }
            return sb.toString();
        }
        return content.asText();
    }

    private String baseUrlOrDefault() {
        String b = (openaiBaseUrl == null || openaiBaseUrl.isBlank())
            ? "https://api.minimaxi.com/v1" : openaiBaseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    /** 错误摘要：压成单行并截断，避免把超长响应体写进 message/日志 */
    private static String safeDetail(String s) {
        if (s == null || s.isBlank()) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    /**
     * 取模型输出文本；取不到视为模型调用失败。
     */
    private String readText(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：模型没有返回内容");
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new BusinessException(ErrorCode.LLM_CALL_FAILED, "模型调用失败：模型返回了空内容");
        }
        return text;
    }

    /**
     * 识别「HTTP 200 但内容是错误体」的情况。
     * <p>MiniMax 的 OpenAI 兼容端点在部分错误下会返回 200 + {@code base_resp.status_code != 0}，
     * 这种响应会被 Spring AI 当成正常回答传下来，必须在这里拦掉。</p>
     */
    private String detectErrorInContent(String content) {
        if (content == null) return null;
        String trimmed = content.trim();
        if (!trimmed.startsWith("{")) return null;
        try {
            JsonNode node = MAPPER.readTree(trimmed);
            if (!node.isObject()) return null;
            if (!node.has("error") && !node.has("base_resp")) return null;
            return readErrorMessage(node);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 从异常里提取模型返回的错误信息。
     * <p>优先从 HTTP 响应体里取 {@code error.message} / {@code base_resp.status_msg}，
     * 取不到再用异常本身的 message。</p>
     */
    private String extractModelError(Throwable e) {
        String fallback = null;
        Throwable t = e;
        while (t != null) {
            // Spring 的 HTTP 异常里带着原始响应体，这是最可靠的错误来源
            if (t instanceof RestClientResponseException http) {
                String fromBody = extractFromJsonBody(http.getResponseBodyAsString());
                if (fromBody != null) return fromBody;
            }

            String raw = t.getMessage();
            if (raw != null && !raw.isBlank()) {
                String fromMessage = extractFromJsonBody(raw);
                if (fromMessage != null) return fromMessage;
                if (fallback == null) fallback = raw;
            } else if (fallback == null) {
                fallback = t.getClass().getSimpleName();
            }

            Throwable cause = t.getCause();
            if (cause == null || cause == t) break;
            t = cause;
        }
        return fallback != null ? fallback : e.getClass().getSimpleName();
    }

    /**
     * 从一段文本里抠出 JSON 响应体并解析错误信息。
     */
    private String extractFromJsonBody(String raw) {
        if (raw == null || raw.isBlank()) return null;
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try {
            JsonNode node = MAPPER.readTree(raw.substring(start, end + 1));
            return readErrorMessage(node);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 读取错误信息，兼容两种格式：
     * <ul>
     *   <li>OpenAI 兼容：{@code {"type":"error","error":{"type":"authorized_error","message":"invalid api key (2049)","http_code":"401"}}}</li>
     *   <li>MiniMax：{@code {"base_resp":{"status_code":2049,"status_msg":"..."}}}</li>
     * </ul>
     */
    private String readErrorMessage(JsonNode node) {
        if (node == null || !node.isObject()) return null;

        JsonNode err = node.get("error");
        if (err != null && err.isObject()) {
            String msg = textOrNull(err.get("message"));
            if (msg == null || msg.isBlank()) msg = textOrNull(err.get("type"));
            if (msg != null && !msg.isBlank()) {
                String code = textOrNull(err.get("http_code"));
                return (code == null || code.isBlank()) ? msg : msg + "（HTTP " + code + "）";
            }
        }

        JsonNode base = node.get("base_resp");
        if (base != null && base.isObject()) {
            String msg = textOrNull(base.get("status_msg"));
            String code = textOrNull(base.get("status_code"));
            if (msg != null && !msg.isBlank()) {
                return (code == null || code.isBlank()) ? msg : msg + "（" + code + "）";
            }
        }

        String msg = textOrNull(node.get("message"));
        if (msg != null && !msg.isBlank()) return msg;
        String msg2 = textOrNull(node.get("msg"));
        if (msg2 != null && !msg2.isBlank()) return msg2;
        return null;
    }

    /** 取文本节点的值，取不到返回 null（区别于 {@link #textOrEmpty} 的空串）。 */
    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        String s = node.asText();
        return s == null ? null : s.trim();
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
            log.warn("LLM 返回中找不到 JSON 数组（长度 {}）", json.length());
            return List.of();
        }

        List<ImportCandidate> result = new ArrayList<>();
        try {
            JsonNode arr = MAPPER.readTree(json);
            if (!arr.isArray()) {
                log.warn("LLM 返回非数组（长度 {}）", json.length());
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
            log.warn("LLM 返回解析失败: {}（长度 {}）", e.getMessage(), json.length());
        }
        return result;
    }

    /**
     * 日志脱敏（H3）：把 JSON 里的 password 值替换成 ***。
     * <p>LLM 的原始返回里带着用户全部明文的账号密码，任何级别的日志都不允许原样落盘。</p>
     */
    static String redactPasswords(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("(\"password\"\\s*:\\s*)\"[^\"]*\"", "$1\"***\"");
    }

    private static String textOrEmpty(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return "";
        String s = v.asText();
        return s == null ? "" : s.trim();
    }
}
