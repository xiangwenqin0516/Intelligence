package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerCategoryRequest;
import com.xwq.intelligence.ledger.dto.LedgerCategoryUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerCategoryResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 记账本类别管理（每个用户一套独立字典）。
 */
@RestController
@RequestMapping("/api/ledger/categories")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_CATEGORY_CRUD_OWN')")
public class LedgerCategoryController {

    private final LedgerCategoryService categoryService;
    private final LedgerSeederService seederService;

    /** kind 为空时返回全部类别。 */
    @GetMapping
    public ApiResponse<List<LedgerCategoryResponse>> list(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false) String kind) {
        // 新用户首次进来时补上系统预置类别
        seederService.ensureSeeded(me.getId());
        return ApiResponse.ok(categoryService.list(me.getId(), kind));
    }

    @PostMapping
    public ApiResponse<LedgerCategoryResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerCategoryRequest request) {
        return ApiResponse.ok(categoryService.create(me.getId(), request));
    }

    /** 局部更新：null 字段表示不修改。 */
    @PutMapping("/{code}")
    public ApiResponse<LedgerCategoryResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable String code,
            @Valid @RequestBody LedgerCategoryUpdateRequest request) {
        return ApiResponse.ok(categoryService.update(me.getId(), code, request));
    }

    /** 系统预置类别不可删；类别下有流水也不可删。 */
    @DeleteMapping("/{code}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable String code) {
        categoryService.delete(me.getId(), code);
        return ApiResponse.ok(null);
    }
}
