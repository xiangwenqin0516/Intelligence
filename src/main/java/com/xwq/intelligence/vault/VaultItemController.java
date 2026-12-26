package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.vault.dto.VaultItemDTO;
import com.xwq.intelligence.vault.dto.VaultItemRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 保管箱条目接口（自己名下的条目）。所有操作自动按当前用户过滤。
 *
 * <ul>
 *   <li>GET  /api/vault/items?appId=&keyword=&reveal=  列表（默认脱敏，reveal=true 全部明文）</li>
 *   <li>GET  /api/vault/items/{id}?reveal=             详情（默认脱敏）</li>
 *   <li>GET  /api/vault/items/{id}/reveal              单条明文（写操作日志）</li>
 *   <li>GET  /api/vault/items/{id}/totp                当前 TOTP 验证码</li>
 *   <li>POST/PUT/DELETE                                增改删</li>
 * </ul>
 *
 * <p><b>自定义密钥</b>：用户启用自定义密钥后，条目用「用户密钥派生出的密钥」加密，
 * 服务端不保存密钥本身，所以每个请求都必须带上它：
 * 请求头 {@code X-Vault-Key}（值为密钥 UTF-8 字节的 Base64）。</p>
 */
@RestController
@RequestMapping("/api/vault/items")
@RequiredArgsConstructor
public class VaultItemController {

    private final VaultItemService service;
    private final VaultKeyService keyService;

    @GetMapping
    public ApiResponse<List<VaultItemDTO>> list(@AuthenticationPrincipal UserPrincipal me,
                                                @RequestParam(required = false) Long appId,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "false") boolean reveal,
                                                @RequestHeader(value = VaultKeyCodec.HEADER,
                                                        required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(service.list(me.getId(), appId, keyword, reveal, ctx));
    }

    @GetMapping("/{id}")
    public ApiResponse<VaultItemDTO> get(@AuthenticationPrincipal UserPrincipal me,
                                         @PathVariable Long id,
                                         @RequestParam(defaultValue = "false") boolean reveal,
                                         @RequestHeader(value = VaultKeyCodec.HEADER,
                                                 required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(service.getById(me.getId(), id, reveal, ctx));
    }

    @GetMapping("/{id}/reveal")
    @PreAuthorize("hasAuthority('VAULT_ITEM_REVEAL_OWN')")
    public ApiResponse<Map<String, String>> reveal(@AuthenticationPrincipal UserPrincipal me,
                                                   @PathVariable Long id,
                                                   @RequestHeader(value = VaultKeyCodec.HEADER,
                                                           required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(Map.of("password", service.revealPassword(me.getId(), id, ctx)));
    }

    /** 该条目当前的 TOTP 验证码（配置了 TOTP 密钥的条目才有） */
    @GetMapping("/{id}/totp")
    @PreAuthorize("hasAuthority('VAULT_ITEM_REVEAL_OWN')")
    public ApiResponse<Map<String, Object>> totp(@AuthenticationPrincipal UserPrincipal me,
                                                 @PathVariable Long id,
                                                 @RequestHeader(value = VaultKeyCodec.HEADER,
                                                         required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(service.totpCode(me.getId(), id, ctx));
    }

    @PostMapping
    public ApiResponse<VaultItemDTO> create(@AuthenticationPrincipal UserPrincipal me,
                                            @Valid @RequestBody VaultItemRequest req,
                                            @RequestHeader(value = VaultKeyCodec.HEADER,
                                                    required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(service.create(me.getId(), req, ctx));
    }

    @PutMapping("/{id}")
    public ApiResponse<VaultItemDTO> update(@AuthenticationPrincipal UserPrincipal me,
                                            @PathVariable Long id,
                                            @Valid @RequestBody VaultItemRequest req,
                                            @RequestHeader(value = VaultKeyCodec.HEADER,
                                                    required = false) String vaultKey) {
        VaultKeyContext ctx = keyService.contextFromHeader(me.getId(), vaultKey);
        return ApiResponse.ok(service.update(me.getId(), id, req, ctx));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal UserPrincipal me,
                                    @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }
}
