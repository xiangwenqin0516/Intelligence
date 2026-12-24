package com.xwq.intelligence.docwallet;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.docwallet.dto.DocCardRequest;
import com.xwq.intelligence.docwallet.dto.DocCardResponse;
import com.xwq.intelligence.security.UserPrincipal;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 证件与卡包接口。所有操作按当前用户过滤，列表与增改响应只返回掩码号码。
 * <ul>
 *   <li>GET    /api/doc-cards              列表（按到期日升序，空值排最后，再按 id 降序）</li>
 *   <li>POST   /api/doc-cards              新建</li>
 *   <li>PUT    /api/doc-cards/{id}         修改</li>
 *   <li>DELETE /api/doc-cards/{id}         删除</li>
 *   <li>GET    /api/doc-cards/{id}/reveal  查看明文号码（需要 VAULT_ITEM_REVEAL_OWN）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/doc-cards")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class DocCardController {

    private final DocCardService service;

    @GetMapping
    public ApiResponse<List<DocCardResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(service.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<DocCardResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody DocCardRequest request) {
        return ApiResponse.ok(service.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<DocCardResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody DocCardRequest request) {
        return ApiResponse.ok(service.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/reveal")
    @PreAuthorize("hasAuthority('VAULT_ITEM_REVEAL_OWN')")
    public ApiResponse<Map<String, String>> reveal(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(Map.of("number", service.revealNumber(me.getId(), id)));
    }
}
