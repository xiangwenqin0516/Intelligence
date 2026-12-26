package com.xwq.intelligence.importfeat;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.importfeat.dto.ImportCommitRequest;
import com.xwq.intelligence.importfeat.dto.ImportCommitResponse;
import com.xwq.intelligence.importfeat.dto.ImportTextRequest;
import com.xwq.intelligence.importfeat.dto.ImportUploadResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.vault.VaultKeyCodec;
import com.xwq.intelligence.vault.VaultKeyContext;
import com.xwq.intelligence.vault.VaultKeyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 粘贴导入接口。
 * <ul>
 *   <li>POST /api/vault/import/text    接收用户粘贴的纯文本 → LLM/正则解析，返回 candidates</li>
 *   <li>POST /api/vault/import/commit  用户确认后写入 vault</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/vault/import")
@RequiredArgsConstructor
public class ImportController {

    private final ImportService importService;
    private final VaultKeyService keyService;

    @PostMapping("/text")
    @PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
    public ApiResponse<ImportUploadResponse> parseText(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody ImportTextRequest request) {
        return ApiResponse.ok(importService.processText(
            me.getId(), request.text(), request.source(), Boolean.TRUE.equals(request.useLlm())));
    }

    @PostMapping("/commit")
    @PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
    public ApiResponse<ImportCommitResponse> commit(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody ImportCommitRequest request,
            @RequestHeader(value = VaultKeyCodec.HEADER, required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(importService.commit(me.getId(), request, ctx));
    }
}
