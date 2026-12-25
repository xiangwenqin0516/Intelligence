package com.xwq.intelligence.reminder;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.reminder.dto.ReminderConsumeRequest;
import com.xwq.intelligence.reminder.dto.ReminderConsumeResponse;
import com.xwq.intelligence.reminder.dto.ReminderPushCandidatesResponse;
import com.xwq.intelligence.reminder.dto.ReminderPushLogResponse;
import com.xwq.intelligence.reminder.dto.ReminderSubscribeRequest;
import com.xwq.intelligence.reminder.dto.ReminderSubscribeResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 提醒推送化接口（F2a）。
 * <ul>
 *   <li>GET  /api/reminders/push-candidates   可推送的提醒候选</li>
 *   <li>POST /api/reminders/subscribe         记一条可用订阅授权</li>
 *   <li>POST /api/reminders/consume           核销一条可用订阅授权</li>
 *   <li>GET  /api/reminders/push-log          最近推送记录</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/reminders")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class ReminderController {

    private final ReminderService reminderService;

    @GetMapping("/push-candidates")
    public ApiResponse<ReminderPushCandidatesResponse> pushCandidates(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(reminderService.pushCandidates(me.getId()));
    }

    @PostMapping("/subscribe")
    public ApiResponse<ReminderSubscribeResponse> subscribe(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody ReminderSubscribeRequest request) {
        return ApiResponse.ok(reminderService.subscribe(me.getId(), request.templateId()));
    }

    @PostMapping("/consume")
    public ApiResponse<ReminderConsumeResponse> consume(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody ReminderConsumeRequest request) {
        return ApiResponse.ok(reminderService.consume(me.getId(), request.templateId()));
    }

    @GetMapping("/push-log")
    public ApiResponse<List<ReminderPushLogResponse>> pushLog(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(value = "limit", required = false) Integer limit) {
        return ApiResponse.ok(reminderService.pushLog(me.getId(), limit));
    }
}
