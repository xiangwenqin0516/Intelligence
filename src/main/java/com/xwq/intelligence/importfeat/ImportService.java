package com.xwq.intelligence.importfeat;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.importfeat.dto.ImportCandidate;
import com.xwq.intelligence.importfeat.dto.ImportCommitRequest;
import com.xwq.intelligence.importfeat.dto.ImportCommitResponse;
import com.xwq.intelligence.importfeat.dto.ImportUploadResponse;
import com.xwq.intelligence.vault.VaultApp;
import com.xwq.intelligence.vault.VaultAppRepository;
import com.xwq.intelligence.vault.VaultItemService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
    private final VaultAppRepository appRepository;
    private final VaultItemService vaultItemService;

    @Value("${app.import.max-text-length-kb:64}")
    private int maxTextLengthKb;

    /**
     * 处理用户粘贴的纯文本，返回候选条目。
     */
    public ImportUploadResponse processText(Long userId, String text, String source) {
        if (text == null || text.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文本内容不能为空");
        }
        if (text.length() > maxTextLengthKb * 1024) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                "文本长度超过 " + maxTextLengthKb + "KB 限制（当前 " + text.length() + " 字符）");
        }

        String src = (source == null || source.isBlank()) ? "pasted-text" : source.trim();
        List<ImportCandidate> candidates = parseText(text, src);

        ImportUploadResponse.Stats stats = statsOf(candidates);
        String method = llmService.isEnabled() ? "llm-or-regex" : "regex";
        return new ImportUploadResponse(candidates, stats, method);
    }

    /**
     * 公共文本解析：优先 LLM，LLM 没产出时走正则。
     * <p><b>LLM 调用失败（模型报错）不会退化到正则</b>——那种情况直接把模型返回的错误信息
     * 抛给调用方，否则用户只会看到一个和真实原因无关的「没有识别到账号密码」。</p>
     */
    private List<ImportCandidate> parseText(String text, String source) {
        // LLM 未启用时返回空列表；模型报错时抛 BusinessException（带原始错误信息）
        List<ImportCandidate> candidates = llmService.extractCredentials(text, source);
        String parseMethod = "llm";

        if (candidates.isEmpty()) {
            candidates = regexParser.parse(text, source);
            parseMethod = "regex";
        }

        log.info("文本解析: source={}, method={}, 候选项={}", source, parseMethod, candidates.size());
        return candidates;
    }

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
     */
    @Transactional
    public ImportCommitResponse commit(Long userId, ImportCommitRequest request) {
        int imported = 0;
        int skipped = 0;
        List<String> newApps = new ArrayList<>();
        List<String> skippedReasons = new ArrayList<>();

        Set<String> processedApps = new HashSet<>();

        for (ImportCommitRequest.Item item : request.items()) {
            try {
                if ((item.username() == null || item.username().isBlank())
                    && (item.password() == null || item.password().isBlank())) {
                    skipped++;
                    skippedReasons.add("用户名和密码都为空，已跳过");
                    continue;
                }

                String appName = (item.appName() == null || item.appName().isBlank())
                    ? "未识别" : item.appName().trim();

                Long appId;
                if (processedApps.contains(appName)) {
                    VaultApp existing = appRepository.findByUserIdAndName(userId, appName)
                        .orElseThrow();
                    appId = existing.getId();
                } else {
                    VaultApp app = appRepository.findByUserIdAndName(userId, appName)
                        .orElseGet(() -> {
                            VaultApp created = appRepository.save(VaultApp.builder()
                                .userId(userId)
                                .name(appName)
                                .itemCount(0)
                                .build());
                            newApps.add(appName);
                            return created;
                        });
                    appId = app.getId();
                    processedApps.add(appName);
                }

                vaultItemService.create(userId, new com.xwq.intelligence.vault.dto.VaultItemRequest(
                    appId,
                    item.username() == null ? "" : item.username(),
                    item.password() == null ? "" : item.password(),
                    item.url(),
                    item.notes()
                ));
                imported++;
            } catch (Exception e) {
                log.warn("导入失败: item={}, err={}", item, e.getMessage());
                skipped++;
                skippedReasons.add(e.getMessage());
            }
        }

        return new ImportCommitResponse(imported, newApps, skipped, skippedReasons);
    }
}
