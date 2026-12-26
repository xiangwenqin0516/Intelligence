package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.vault.dto.VaultKeyDisableRequest;
import com.xwq.intelligence.vault.dto.VaultKeyRequest;
import com.xwq.intelligence.vault.dto.VaultKeyStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 保管箱自定义密钥管理接口。
 *
 * <ul>
 *   <li>GET    /api/vault/key            查询是否已启用自定义密钥</li>
 *   <li>POST   /api/vault/key            启用（或更换）自定义密钥</li>
 *   <li>DELETE /api/vault/key            停用自定义密钥（条目改回服务端主密钥加密）</li>
 * </ul>
 *
 * <p>密钥本身只在请求体里出现一次，服务端<b>不落库</b>；只保存盐 + 校验密文。</p>
 */
@RestController
@RequestMapping("/api/vault/key")
@RequiredArgsConstructor
public class VaultKeyController {

    private final VaultKeyService keyService;

    @GetMapping
    @PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
    public ApiResponse<VaultKeyStatus> status(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestHeader(value = VaultKeyCodec.HEADER, required = false) String vaultKey) {
        String rawKey = VaultKeyCodec.decode(vaultKey);
        return ApiResponse.ok(keyService.status(me.getId(), rawKey));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
    @Transactional
    public ApiResponse<VaultKeyStatus> enable(@AuthenticationPrincipal UserPrincipal me,
                                              @Valid @RequestBody VaultKeyRequest request) {
        boolean encryptUsernames = request.encryptUsernames() == null || request.encryptUsernames();
        keyService.enable(me.getId(), request.key(), request.currentKey(), encryptUsernames);
        return ApiResponse.ok(keyService.status(me.getId(), request.key()));
    }

    /**
     * 停用自定义密钥（条目改回服务端主密钥加密）。
     *
     * <p>当前密钥可以从两个地方给，任选其一：</p>
     * <ul>
     *   <li>请求体 {@code {"currentKey": "..."}}；</li>
     *   <li>请求头 {@code X-Vault-Key}（Base64 编码的密钥）——
     *       小程序端的 {@code wx.request} 对 DELETE 带 body 的支持不够稳，用请求头更可靠，
     *       而且密钥不会出现在 URL 与访问日志里。</li>
     * </ul>
     */
    @DeleteMapping
    @PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
    @Transactional
    public ApiResponse<VaultKeyStatus> disable(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestBody(required = false) VaultKeyDisableRequest request,
            @RequestHeader(value = VaultKeyCodec.HEADER, required = false) String vaultKey) {
        String currentKey = request != null && request.currentKey() != null
            ? request.currentKey()
            : VaultKeyCodec.decode(vaultKey);
        keyService.disable(me.getId(), currentKey);
        return ApiResponse.ok(keyService.status(me.getId(), null));
    }
}
