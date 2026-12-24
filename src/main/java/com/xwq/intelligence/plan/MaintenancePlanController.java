package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.plan.dto.MaintenancePlanRequest;
import com.xwq.intelligence.plan.dto.MaintenancePlanResponse;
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
 * 车辆保养计划接口。
 * <ul>
 *   <li>GET    /api/maintenance-plans          列表（含下次到期、剩余公里/天数、状态）</li>
 *   <li>POST   /api/maintenance-plans          新建</li>
 *   <li>PUT    /api/maintenance-plans/{id}     修改</li>
 *   <li>DELETE /api/maintenance-plans/{id}     删除</li>
 *   <li>POST   /api/maintenance-plans/{id}/done 标记本次保养完成</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/maintenance-plans")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class MaintenancePlanController {

    private final MaintenancePlanService service;

    @GetMapping
    public ApiResponse<List<MaintenancePlanResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(service.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<MaintenancePlanResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody MaintenancePlanRequest request) {
        return ApiResponse.ok(service.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<MaintenancePlanResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody MaintenancePlanRequest request) {
        return ApiResponse.ok(service.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/done")
    public ApiResponse<MaintenancePlanResponse> done(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(service.done(me.getId(), id));
    }
}
