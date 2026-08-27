package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.vault.dto.VaultAppDTO;
import com.xwq.intelligence.vault.dto.VaultAppRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 保管箱应用管理（自己的应用）。所有操作自动按当前用户过滤。
 */
@RestController
@RequestMapping("/api/vault/apps")
@PreAuthorize("hasAuthority('VAULT_APP_CRUD_OWN')")
public class VaultAppController {

    private final VaultAppService service;

    public VaultAppController(VaultAppService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<VaultAppDTO>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(service.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<VaultAppDTO> create(@AuthenticationPrincipal UserPrincipal me,
                                           @Valid @RequestBody VaultAppRequest req) {
        return ApiResponse.ok(service.create(me.getId(), req));
    }

    @PutMapping("/{id}")
    public ApiResponse<VaultAppDTO> update(@AuthenticationPrincipal UserPrincipal me,
                                           @PathVariable Long id,
                                           @Valid @RequestBody VaultAppRequest req) {
        return ApiResponse.ok(service.update(me.getId(), id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal UserPrincipal me,
                                    @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }
}
