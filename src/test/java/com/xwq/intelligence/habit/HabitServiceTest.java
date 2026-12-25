package com.xwq.intelligence.habit;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.habit.dto.HabitCheckinRequest;
import com.xwq.intelligence.habit.dto.HabitCheckinResponse;
import com.xwq.intelligence.habit.dto.HabitResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * {@link HabitService} 单元测试。
 *
 * <p>打卡记录用内存 Map 假实现（Mockito answer），这样 ADD 累加 / SET 幂等这类
 * 「读—改—写」语义才能被真正验证，而不是每次都返回一条新记录。</p>
 */
@ExtendWith(MockitoExtension.class)
class HabitServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long HABIT_ID = 1L;

    @Mock private HabitRepository habitRepository;
    @Mock private HabitCheckinRepository checkinRepository;

    @InjectMocks private HabitService habitService;

    /** 内存版打卡表：key = habitId|date */
    private final Map<String, HabitCheckin> checkins = new LinkedHashMap<>();
    private Habit habit;

    @BeforeEach
    void setUp() {
        habit = Habit.builder()
            .id(HABIT_ID)
            .userId(USER_ID)
            .name("早起")
            .icon("🌅")
            .targetCount(1)
            .sortOrder(0)
            .archived(false)
            .build();

        lenient().when(habitRepository.findByIdAndUserId(HABIT_ID, USER_ID)).thenReturn(Optional.of(habit));
        lenient().when(habitRepository.findByUserIdOrderBySortOrderAscIdAsc(USER_ID))
            .thenAnswer(inv -> List.of(habit));
        lenient().when(habitRepository.findByUserIdAndArchivedFalseOrderBySortOrderAscIdAsc(USER_ID))
            .thenAnswer(inv -> List.of(habit));

        lenient().when(checkinRepository.findByHabitIdAndUserIdAndCheckDate(anyLong(), anyLong(), any()))
            .thenAnswer(inv -> Optional.ofNullable(checkins.get(key(inv.getArgument(0), inv.getArgument(2)))));

        lenient().when(checkinRepository.save(any(HabitCheckin.class))).thenAnswer(inv -> {
            HabitCheckin c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId((long) checkins.size() + 1);
            }
            checkins.put(key(c.getHabitId(), c.getCheckDate()), c);
            return c;
        });

        lenient().doAnswer(inv -> {
            HabitCheckin c = inv.getArgument(0);
            checkins.remove(key(c.getHabitId(), c.getCheckDate()));
            return null;
        }).when(checkinRepository).delete(any(HabitCheckin.class));

        lenient().when(checkinRepository.findByUserIdAndCheckDateBetweenOrderByCheckDateAsc(anyLong(), any(), any()))
            .thenAnswer(inv -> {
                Long userId = inv.getArgument(0);
                LocalDate from = inv.getArgument(1);
                LocalDate to = inv.getArgument(2);
                List<HabitCheckin> hit = new ArrayList<>();
                for (HabitCheckin c : checkins.values()) {
                    if (c.getUserId().equals(userId)
                        && !c.getCheckDate().isBefore(from) && !c.getCheckDate().isAfter(to)) {
                        hit.add(c);
                    }
                }
                return hit;
            });
    }

    @Test
    void addMode_accumulatesCountOnRepeatedCalls() {
        LocalDate today = LocalDate.now();

        HabitCheckinResponse first = habitService.checkin(USER_ID, HABIT_ID,
            new HabitCheckinRequest("ADD", null, null, today));
        assertEquals(1, first.count(), "首次打卡 count 应为 1");

        HabitCheckinResponse second = habitService.checkin(USER_ID, HABIT_ID,
            new HabitCheckinRequest("ADD", null, null, today));
        assertEquals(2, second.count(), "ADD 模式重复调用应累加到 2");

        assertEquals(1, checkins.size(), "同一天只应有一条记录");
    }

    @Test
    void addMode_withExplicitDeltaAddsThatAmount() {
        LocalDate today = LocalDate.now();

        HabitCheckinResponse r = habitService.checkin(USER_ID, HABIT_ID,
            new HabitCheckinRequest("ADD", 3, null, today));
        assertEquals(3, r.count());
    }

    @Test
    void setMode_isIdempotentOnRepeatedCalls() {
        LocalDate today = LocalDate.now();

        HabitCheckinResponse first = habitService.checkin(USER_ID, HABIT_ID,
            new HabitCheckinRequest("SET", null, 3, today));
        assertEquals(3, first.count());

        HabitCheckinResponse second = habitService.checkin(USER_ID, HABIT_ID,
            new HabitCheckinRequest("SET", null, 3, today));
        assertEquals(3, second.count(), "SET 模式重复调用结果应保持不变");

        assertEquals(1, checkins.size());
    }

    @Test
    void futureCheckDate_isRejected() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        BusinessException ex = assertThrows(BusinessException.class, () -> habitService.checkin(
            USER_ID, HABIT_ID, new HabitCheckinRequest("ADD", null, null, tomorrow)));
        assertEquals(ErrorCode.BAD_REQUEST, ex.getCode());
        assertEquals("不能给未来的日期打卡", ex.getMessage());
    }

    @Test
    void cancelCheckin_removesTheRecord() {
        LocalDate today = LocalDate.now();
        habitService.checkin(USER_ID, HABIT_ID, new HabitCheckinRequest("ADD", null, null, today));
        assertEquals(1, checkins.size());

        habitService.cancelCheckin(USER_ID, HABIT_ID, today);
        assertTrue(checkins.isEmpty(), "取消打卡后当天记录应被删除");
    }

    @Test
    void streak_countsConsecutiveDaysFromToday() {
        LocalDate today = LocalDate.now();
        seed(today, 1);
        seed(today.minusDays(1), 1);
        seed(today.minusDays(2), 1);
        seed(today.minusDays(4), 1); // 中间断一天，不计入

        HabitResponse resp = habitService.list(USER_ID).get(0);
        assertEquals(3, resp.streak());
        assertEquals(1, resp.todayCount());
    }

    @Test
    void streak_fallsBackToYesterday_whenTodayNotChecked() {
        LocalDate today = LocalDate.now();
        seed(today.minusDays(1), 1);
        seed(today.minusDays(2), 1);

        HabitResponse resp = habitService.list(USER_ID).get(0);
        assertEquals(2, resp.streak(), "今天还没打卡时从昨天起算，不算断签");
        assertEquals(0, resp.todayCount());
    }

    @Test
    void streak_countsOnlyDaysReachingTargetCount() {
        LocalDate today = LocalDate.now();
        habit.setTargetCount(2);
        seed(today, 1);        // 未达标
        seed(today.minusDays(1), 2); // 达标

        HabitResponse resp = habitService.list(USER_ID).get(0);
        assertEquals(1, resp.streak(), "count 未达 targetCount 的当天不算完成");
    }

    @Test
    void completionRate_completedDaysOverLast30Days() {
        LocalDate today = LocalDate.now();
        seed(today, 1);
        seed(today.minusDays(1), 1);
        seed(today.minusDays(2), 1);

        HabitResponse resp = habitService.list(USER_ID).get(0);
        assertEquals(0.1, resp.completionRate(), 1e-9, "3 天完成 / 30 天窗口 = 0.1");
    }

    @Test
    void completionRate_isOne_whenEveryDayOfWindowCompleted() {
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 30; i++) {
            seed(today.minusDays(i), 1);
        }

        HabitResponse resp = habitService.list(USER_ID).get(0);
        assertEquals(1.0, resp.completionRate(), 1e-9);
    }

    // ---------------------------------------------------------------- 辅助

    private void seed(LocalDate date, int count) {
        HabitCheckin c = HabitCheckin.builder()
            .id((long) checkins.size() + 1)
            .habitId(HABIT_ID)
            .userId(USER_ID)
            .checkDate(date)
            .count(count)
            .build();
        checkins.put(key(HABIT_ID, date), c);
    }

    private static String key(Long habitId, LocalDate date) {
        return habitId + "|" + date;
    }
}
