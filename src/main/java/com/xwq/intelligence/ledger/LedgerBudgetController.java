package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerBudgetRequest;
import com.xwq.intelligence.ledger.dto.LedgerBudgetUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerBudgetResponse;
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

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * 记账本预算管理。
 * <p>口径：只统计 EXPENSE 流水，TRANSFER 与 INCOME 不计入预算。</p>
 */
@RestController
@RequestMapping("/api/ledger/budgets")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_BUDGET_CRUD_OWN')")
public class LedgerBudgetController {

    private final LedgerBudgetService budgetService;

    /**
     * 列出预算并附带当前周期的执行进度。
     *
     * @param month 形如 2026-12，按该月最后一天计算进度；不传则按今天
     * @param on    形如 2026-12-13，按该日计算进度（与 month 二选一）
     */
    @GetMapping
    public ApiResponse<List<LedgerBudgetResponse>> list(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String on) {
        return ApiResponse.ok(budgetService.list(me.getId(), resolveDate(month, on)));
    }

    /** 进度视图，与 list 返回相同内容（保留设计文档中的独立端点）。 */
    @GetMapping("/progress")
    public ApiResponse<List<LedgerBudgetResponse>> progress(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String on) {
        return ApiResponse.ok(budgetService.list(me.getId(), resolveDate(month, on)));
    }

    @PostMapping
    public ApiResponse<LedgerBudgetResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerBudgetRequest request) {
        return ApiResponse.ok(budgetService.create(me.getId(), request));
    }

    /** 局部更新：null 字段表示不修改。 */
    @PutMapping("/{id}")
    public ApiResponse<LedgerBudgetResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody LedgerBudgetUpdateRequest request) {
        return ApiResponse.ok(budgetService.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        budgetService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }

    /** month 参数取该月最后一天（看整月进度），on 参数直接用该日。 */
    private LocalDate resolveDate(String month, String on) {
        if (month != null && !month.isBlank()) {
            return YearMonth.parse(month.trim()).atEndOfMonth();
        }
        if (on != null && !on.isBlank()) {
            return LocalDate.parse(on.trim());
        }
        return LocalDate.now();
    }
}
