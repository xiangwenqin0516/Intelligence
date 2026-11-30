package com.xwq.intelligence.expense;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.expense.dto.ExpenseCategoryResponse;
import com.xwq.intelligence.security.UserPrincipal;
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
 * 费用类别管理。
 */
@RestController
@RequestMapping("/api/expense-categories")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class ExpenseCategoryController {

    private final ExpenseCategoryService categoryService;

    @GetMapping
    public ApiResponse<List<ExpenseCategoryResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        // 首次访问时懒加载预置
        categoryService.seedPresetsForUser(me.getId());
        return ApiResponse.ok(categoryService.list(me.getId()).stream()
            .map(ExpenseCategoryResponse::from).toList());
    }

    /**
     * 新建自定义类别。
     * <p>body: { code, name, icon, metaSchema }</p>
     */
    @PostMapping
    public ApiResponse<ExpenseCategoryResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestBody Map<String, String> body) {
        String code = body.get("code");
        String name = body.get("name");
        String icon = body.get("icon");
        String meta = body.get("metaSchema");
        ExpenseCategory c = categoryService.create(me.getId(), code, name, icon, meta);
        return ApiResponse.ok(ExpenseCategoryResponse.from(c));
    }

    @PutMapping("/{code}")
    public ApiResponse<ExpenseCategoryResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable String code,
            @RequestBody Map<String, String> body) {
        ExpenseCategory c = categoryService.update(me.getId(), code,
            body.get("name"), body.get("icon"), body.get("metaSchema"));
        return ApiResponse.ok(ExpenseCategoryResponse.from(c));
    }

    @DeleteMapping("/{code}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable String code) {
        categoryService.delete(me.getId(), code);
        return ApiResponse.ok(null);
    }
}
