package com.xwq.intelligence.subscription;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.subscription.dto.SubscriptionRequest;
import com.xwq.intelligence.subscription.dto.SubscriptionResponse;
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
 * 订阅与会员接口。
 * <ul>
 *   <li>GET    /api/subscriptions             列表（按下次续费日升序，空值排最后，再按名称）</li>
 *   <li>POST   /api/subscriptions             新建</li>
 *   <li>PUT    /api/subscriptions/{id}        修改</li>
 *   <li>DELETE /api/subscriptions/{id}        删除</li>
 *   <li>POST   /api/subscriptions/{id}/renew  手动续费（按周期推进下次续费日）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/subscriptions")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_ENTRY_CRUD_OWN')")
public class SubscriptionController {

    private final SubscriptionService service;

    @GetMapping
    public ApiResponse<List<SubscriptionResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(service.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<SubscriptionResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody SubscriptionRequest request) {
        return ApiResponse.ok(service.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<SubscriptionResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody SubscriptionRequest request) {
        return ApiResponse.ok(service.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        service.delete(me.getId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/renew")
    public ApiResponse<SubscriptionResponse> renew(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(service.renew(me.getId(), id));
    }
}
