package com.xwq.intelligence.expense;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.expense.dto.ExpenseRequest;
import com.xwq.intelligence.expense.dto.ExpenseResponse;
import com.xwq.intelligence.expense.dto.ExpenseStatsResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.util.List;

/**
 * 费用记录管理（覆盖油耗/保险/保养/停车/过路/其他）。
 */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class ExpenseController {

    private final ExpenseService expenseService;
    private final ExpenseStatsService statsService;

    @GetMapping("/api/vehicles/{vehicleId}/expenses")
    public ApiResponse<List<ExpenseResponse>> list(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) String category) {
        return ApiResponse.ok(expenseService.listByVehicle(me.getId(), vehicleId, category));
    }

    @PostMapping("/api/vehicles/{vehicleId}/expenses")
    public ApiResponse<ExpenseResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @Valid @RequestBody ExpenseRequest request) {
        return ApiResponse.ok(expenseService.create(me.getId(), vehicleId, request));
    }

    @PutMapping("/api/expenses/{id}")
    public ApiResponse<ExpenseResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody ExpenseRequest request) {
        return ApiResponse.ok(expenseService.update(me.getId(), id, request));
    }

    @DeleteMapping("/api/expenses/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        expenseService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/api/vehicles/{vehicleId}/expense-stats")
    public ApiResponse<ExpenseStatsResponse> stats(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(statsService.stats(me.getId(), vehicleId, from, to));
    }
}
