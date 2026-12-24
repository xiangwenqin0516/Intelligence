package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.plan.dto.RecurringBillRequest;
import com.xwq.intelligence.plan.dto.RecurringBillResponse;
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

/**
 * 周期账单接口。
 * <ul>
 *   <li>GET    /api/recurring-bills             列表（顺带把到期自动账单入账）</li>
 *   <li>POST   /api/recurring-bills             新建</li>
 *   <li>PUT    /api/recurring-bills/{id}        修改</li>
 *   <li>DELETE /api/recurring-bills/{id}        删除</li>
 *   <li>POST   /api/recurring-bills/{id}/confirm 手动确认一期（记一笔并推期）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/recurring-bills")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class RecurringBillController {

    private final RecurringBillService service;

    @GetMapping
    public ApiResponse<List<RecurringBillResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(service.listAndMaterialize(me.getId()));
    }

    @PostMapping
    public ApiResponse<RecurringBillResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody RecurringBillRequest request) {
        return ApiResponse.ok(service.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<RecurringBillResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody RecurringBillRequest request) {
        return ApiResponse.ok(service.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/confirm")
    public ApiResponse<RecurringBillResponse> confirm(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(service.confirm(me.getId(), id));
    }
}
