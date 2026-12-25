package com.xwq.intelligence.reminder;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.plan.TodoBoardService;
import com.xwq.intelligence.plan.dto.TodoBoardResponse;
import com.xwq.intelligence.reminder.dto.ReminderConsumeResponse;
import com.xwq.intelligence.reminder.dto.ReminderPushCandidatesResponse;
import com.xwq.intelligence.reminder.dto.ReminderSubscribeResponse;
import com.xwq.intelligence.user.Role;
import com.xwq.intelligence.user.User;
import com.xwq.intelligence.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ReminderService} 单元测试。
 *
 * <p>覆盖：候选过滤与排序、订阅授权（openid 来自服务端 / 未绑定微信报错）、额度核销流转。</p>
 */
@ExtendWith(MockitoExtension.class)
class ReminderServiceTest {

    private static final Long USER_ID = 1L;

    @Mock private TodoBoardService todoBoardService;
    @Mock private ReminderSubscriptionRepository subscriptionRepository;
    @Mock private ReminderPushLogRepository pushLogRepository;
    @Mock private UserRepository userRepository;

    @InjectMocks private ReminderService reminderService;

    @BeforeEach
    void setUp() {
        lenient().when(subscriptionRepository.existsByUserIdAndStatusAndAuthorizedAtAfter(anyLong(), anyString(), any()))
            .thenReturn(false);
    }

    @Test
    void pushCandidates_filtersAndSortsByDaysLeft() {
        LocalDate today = LocalDate.now();
        List<TodoBoardResponse.Item> items = List.of(
            new TodoBoardResponse.Item("TODO", 3L, "交话费", "手机", today.plusDays(5), 5L, "SOON", "OTHER"),
            new TodoBoardResponse.Item("TODO", 1L, "房租", "每月", today.minusDays(3), -3L, "OVERDUE", "OTHER"),
            new TodoBoardResponse.Item("BILL", 2L, "宽带", "100M", today, 0L, "SOON", "BILL"),
            new TodoBoardResponse.Item("BILL", 4L, "保险", "车险", today.plusDays(30), 30L, "OK", "VEHICLE")
        );
        when(todoBoardService.board(USER_ID)).thenReturn(new TodoBoardResponse(items,
            new TodoBoardResponse.Summary(1, 2, items.size())));

        ReminderPushCandidatesResponse resp = reminderService.pushCandidates(USER_ID);

        assertEquals(3, resp.count(), "只保留逾期 + 7 天内到期");
        assertEquals(1L, resp.candidates().get(0).sourceId(), "逾期最前");
        assertEquals(0, resp.candidates().get(0).priority(), "逾期优先级 0");
        assertEquals(2L, resp.candidates().get(1).sourceId(), "其次是今天到期");
        assertEquals(1, resp.candidates().get(1).priority(), "今天优先级 1");
        assertEquals(3L, resp.candidates().get(2).sourceId(), "再次是 7 天内到期");
        assertEquals(2, resp.candidates().get(2).priority(), "7 天内优先级 2");
        assertFalse(resp.hasAvailableQuota());
    }

    @Test
    void subscribe_usesServerSideOpenid() {
        User user = User.builder().id(USER_ID).username("alice").passwordHash("x")
            .role(Role.USER).status(1).failedAttempts(0)
            .wxOpenid("openid-123").build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(subscriptionRepository.save(any(ReminderSubscription.class))).thenAnswer(inv -> {
            ReminderSubscription s = inv.getArgument(0);
            s.setId(10L);
            return s;
        });

        ReminderSubscribeResponse resp = reminderService.subscribe(USER_ID, "TPL_1");

        assertEquals("TPL_1", resp.templateId());
        assertEquals("AVAILABLE", resp.status());
        verify(subscriptionRepository).save(any(ReminderSubscription.class));
    }

    @Test
    void subscribe_withoutWxBinding_throws() {
        User user = User.builder().id(USER_ID).username("alice").passwordHash("x")
            .role(Role.USER).status(1).failedAttempts(0)
            .wxOpenid(null).build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> reminderService.subscribe(USER_ID, "TPL_1"));
        assertEquals(ErrorCode.WX_NOT_BOUND, ex.getCode());
        assertEquals("当前账号未绑定微信，无法接收提醒", ex.getMessage());
    }

    @Test
    void consume_marksTheOldestAvailableSubscriptionConsumed() {
        ReminderSubscription s = ReminderSubscription.builder()
            .id(5L).userId(USER_ID).openid("openid-123").templateId("TPL_1")
            .authorizedAt(Instant.now().minusSeconds(60)).status("AVAILABLE").build();
        when(subscriptionRepository.findFirstByUserIdAndTemplateIdAndStatusOrderByAuthorizedAtAsc(
            USER_ID, "TPL_1", "AVAILABLE")).thenReturn(Optional.of(s));
        when(subscriptionRepository.save(any(ReminderSubscription.class))).thenAnswer(inv -> inv.getArgument(0));

        ReminderConsumeResponse resp = reminderService.consume(USER_ID, "TPL_1");

        assertTrue(resp.consumed());
        assertEquals("CONSUMED", s.getStatus());
        assertTrue(s.getConsumedAt() != null);
    }

    @Test
    void consume_withoutAvailableQuota_returnsFalse() {
        when(subscriptionRepository.findFirstByUserIdAndTemplateIdAndStatusOrderByAuthorizedAtAsc(
            USER_ID, "TPL_1", "AVAILABLE")).thenReturn(Optional.empty());

        ReminderConsumeResponse resp = reminderService.consume(USER_ID, "TPL_1");

        assertFalse(resp.consumed(), "没有可用授权时不报错，只返回 consumed=false");
    }

    @Test
    void hasAvailableQuota_reflectsRepositoryState() {
        when(subscriptionRepository.existsByUserIdAndStatusAndAuthorizedAtAfter(anyLong(), anyString(), any()))
            .thenReturn(true);
        assertTrue(reminderService.hasAvailableQuota(USER_ID));
    }
}
