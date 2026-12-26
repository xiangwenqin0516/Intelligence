package com.xwq.intelligence.importfeat;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.importfeat.dto.ImportCandidate;
import com.xwq.intelligence.importfeat.dto.ImportCommitRequest;
import com.xwq.intelligence.importfeat.dto.ImportCommitResponse;
import com.xwq.intelligence.importfeat.dto.ImportUploadResponse;
import com.xwq.intelligence.vault.VaultKeyContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 粘贴导入业务：用户粘贴纯文本（手机备忘录、应用设置邮件、便签等）
 * → LLM/正则解析 → 用户确认 → 写入 vault。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportService {

    private final LlmService llmService;
    private final RegexParser regexParser;
    private final ImportItemWriter itemWriter;

    @Value("${app.import.max-text-length-kb:64}")
    private int maxTextLengthKb;

    /**
     * 处理用户粘贴的纯文本，返回候选条目。
     *
     * <p>C2: 粘贴内容里经常带明文密码。只有调用方显式传 {@code useLlm=true} 且服务端启用 LLM 时
     * 才会把文本发往 MiniMax；默认只走本地正则（完全离线）。</p>
     */
    public ImportUploadResponse processText(Long userId, String text, String source, boolean useLlm) {
        if (text == null || text.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文本内容不能为空");
        }
        if (text.length() > maxTextLengthKb * 1024) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                "文本长度超过 " + maxTextLengthKb + "KB 限制（当前 " + text.length() + " 字符）");
        }

        String src = (source == null || source.isBlank()) ? "pasted-text" : source.trim();
        ParsedText parsed = parseText(text, src, useLlm);

        ImportUploadResponse.Stats stats = statsOf(parsed.candidates());
        return new ImportUploadResponse(parsed.candidates(), stats, parsed.method());
    }

    /**
     * 公共文本解析：仅当显式开启且 LLM 可用时调用模型，否则走正则；LLM 没产出时也走正则。
     * <p><b>LLM 调用失败（模型报错）不会退化到正则</b>——那种情况直接把模型返回的错误信息
     * 抛给调用方，否则用户只会看到一个和真实原因无关的「没有识别到账号密码」。</p>
     */
    private ParsedText parseText(String text, String source, boolean useLlm) {
        if (useLlm && llmService.isEnabled()) {
            // 模型报错时抛 BusinessException（带原始错误信息）
            List<ImportCandidate> candidates = llmService.extractCredentials(text, source);
            if (!candidates.isEmpty()) {
                log.info("文本解析: source={}, method=llm, 候选项={}", source, candidates.size());
                return new ParsedText(candidates, "llm");
            }
        }
        List<ImportCandidate> candidates = regexParser.parse(text, source);
        log.info("文本解析: source={}, method=regex, 候选项={}", source, candidates.size());
        return new ParsedText(candidates, "regex");
    }

    private record ParsedText(List<ImportCandidate> candidates, String method) {}

    private ImportUploadResponse.Stats statsOf(List<ImportCandidate> all) {
        int high = 0, low = 0;
        for (ImportCandidate c : all) {
            if (c.confidence() >= 0.6) high++;
            else low++;
        }
        return new ImportUploadResponse.Stats(all.size(), high, low);
    }

    /**
     * 用户确认后，把选中的条目写入 vault。
     *
     * <p>M1: 刻意<b>不加</b> {@code @Transactional} —— 逐条落库交给 {@link ImportItemWriter}
     * （每条一个独立事务）。原先整体一个事务时，某条失败会经代理把外层事务标记成
     * rollback-only，外层 catch 住也会在提交时抛 UnexpectedRollbackException，
     * 导致整批 500 回滚，与返回的 imported/skipped 统计自相矛盾。</p>
     *
     * @param keyCtx 保管箱密钥上下文：决定写入时用服务端主密钥还是用户自定义密钥
     */
    public ImportCommitResponse commit(Long userId, ImportCommitRequest request, VaultKeyContext keyCtx) {
        int imported = 0;
        int skipped = 0;
        List<String> newApps = new ArrayList<>();
        List<String> skippedReasons = new ArrayList<>();

        for (ImportCommitRequest.Item item : request.items()) {
            if ((item.username() == null || item.username().isBlank())
                && (item.password() == null || item.password().isBlank())) {
                skipped++;
                skippedReasons.add("用户名和密码都为空，已跳过");
                continue;
            }

            String appName = (item.appName() == null || item.appName().isBlank())
                ? "未识别" : item.appName().trim();

            try {
                ImportItemWriter.Result result = itemWriter.createItem(userId, appName, item, keyCtx);
                if (result.newApp()) {
                    newApps.add(appName);
                }
                imported++;
            } catch (Exception e) {
                // H3: 不再打印整个 item（record 的 toString 含明文 password）
                log.warn("导入失败: appName={}, username={}, err={}",
                    appName, item.username(), e.getMessage());
                skipped++;
                skippedReasons.add(e.getMessage() != null
                    ? e.getMessage() : e.getClass().getSimpleName());
            }
        }

        return new ImportCommitResponse(imported, newApps, skipped, skippedReasons);
    }
}
