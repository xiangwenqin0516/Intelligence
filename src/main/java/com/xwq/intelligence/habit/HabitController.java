package com.xwq.intelligence.habit;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.habit.dto.HabitCalendarEntry;
import com.xwq.intelligence.habit.dto.HabitCheckinRequest;
import com.xwq.intelligence.habit.dto.HabitCheckinResponse;
import com.xwq.intelligence.habit.dto.HabitRequest;
import com.xwq.intelligence.habit.dto.HabitResponse;
import com.xwq.intelligence.habit.dto.HabitSummaryResponse;
import com.xwq.intelligence.habit.dto.HabitTodayResponse;
import com.xwq.intelligence.habit.dto.HabitUpdateRequest;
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
 * 习惯打卡接口（F1）。
 * <ul>
 *   <li>GET    /api/habits                     习惯列表（含 todayCount / streak / completionRate）</li>
 *   <li>GET    /api/habits/today               首页打卡卡片（精简，未归档）</li>
 *   <li>POST   /api/habits                     新建</li>
 *   <li>PUT    /api/habits/{id}                局部更新</li>
 *   <li>DELETE /api/habits/{id}                删除（含打卡记录）</li>
 *   <li>POST   /api/habits/{id}/checkin        打卡（ADD 累加 / SET 覆盖）</li>
 *   <li>DELETE /api/habits/{id}/checkin        取消某天打卡</li>
 *   <li>GET    /api/habits/{id}/calendar       打卡日历</li>
 *   <li>GET    /api/habits/summary             今日打卡汇总</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/habits")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class HabitController {

    private final HabitService habitService;

    @GetMapping
    public ApiResponse<List<HabitResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(habitService.list(me.getId()));
    }

    @GetMapping("/today")
    public ApiResponse<List<HabitTodayResponse>> today(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(habitService.today(me.getId()));
    }

    @GetMapping("/summary")
    public ApiResponse<HabitSummaryResponse> summary(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(habitService.summary(me.getId()));
    }

    @PostMapping
    public ApiResponse<HabitResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody HabitRequest request) {
        return ApiResponse.ok(habitService.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<HabitResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody HabitUpdateRequest request) {
        return ApiResponse.ok(habitService.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        habitService.delete(me.getId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/checkin")
    public ApiResponse<HabitCheckinResponse> checkin(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody HabitCheckinRequest request) {
        return ApiResponse.ok(habitService.checkin(me.getId(), id, request));
    }

    @DeleteMapping("/{id}/checkin")
    public ApiResponse<Void> cancelCheckin(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        habitService.cancelCheckin(me.getId(), id, date);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/calendar")
    public ApiResponse<List<HabitCalendarEntry>> calendar(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @RequestParam("month") String month) {
        return ApiResponse.ok(habitService.calendar(me.getId(), id, month));
    }
}
