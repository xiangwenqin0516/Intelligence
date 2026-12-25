package com.xwq.intelligence.habit;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.habit.dto.HabitCalendarEntry;
import com.xwq.intelligence.habit.dto.HabitCheckinRequest;
import com.xwq.intelligence.habit.dto.HabitCheckinResponse;
import com.xwq.intelligence.habit.dto.HabitRequest;
import com.xwq.intelligence.habit.dto.HabitResponse;
import com.xwq.intelligence.habit.dto.HabitSummaryResponse;
import com.xwq.intelligence.habit.dto.HabitTodayResponse;
import com.xwq.intelligence.habit.dto.HabitUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 习惯打卡服务（F1）。
 * <p>核心语义：</p>
 * <ul>
 *   <li>打卡 <b>ADD</b>：同一天已有记录 → count = count + delta；无记录 → 插入 count = delta（重复调用会累加，不幂等）</li>
 *   <li>打卡 <b>SET</b>：同一天已有记录 → count = 请求的 count；无记录 → 插入（重复调用结果不变，幂等）</li>
 *   <li>打卡日期只允许 [今天-365天, 今天]，未来日期直接报错</li>
 *   <li><b>streak</b>：从今天往回数连续「达标」的天数；今天还没达标时从昨天开始数（白天没打卡不算断签）</li>
 *   <li><b>completionRate</b>：最近 30 天达标天数 / 30，保留 4 位小数</li>
 * </ul>
 * <p>「达标」= 当天 count &gt;= targetCount（targetCount 默认 1，即 count &gt; 0）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HabitService {

    /** 每天目标次数下限 */
    private static final int MIN_TARGET_COUNT = 1;
    /** 每天目标次数上限 */
    private static final int MAX_TARGET_COUNT = 999;
    /** 最多可回补到多少天前 */
    private static final int MAX_BACK_DAYS = 365;
    /** 完成率统计窗口（天） */
    private static final int COMPLETION_WINDOW_DAYS = 30;
    /** 打卡模式 */
    private static final String MODE_ADD = "ADD";
    private static final String MODE_SET = "SET";

    private final HabitRepository habitRepository;
    private final HabitCheckinRepository checkinRepository;

    /** 全部习惯（含已归档） */
    @Transactional(readOnly = true)
    public List<HabitResponse> list(Long userId) {
        LocalDate today = LocalDate.now();
        Map<Long, Map<LocalDate, Integer>> stats = loadStats(userId, today);
        return habitRepository.findByUserIdOrderBySortOrderAscIdAsc(userId).stream()
            .map(h -> toResponse(h, today, stats))
            .toList();
    }

    /** 首页打卡卡片：只含未归档习惯 */
    @Transactional(readOnly = true)
    public List<HabitTodayResponse> today(Long userId) {
        LocalDate today = LocalDate.now();
        Map<Long, Map<LocalDate, Integer>> stats = loadStats(userId, today);
        return habitRepository.findByUserIdAndArchivedFalseOrderBySortOrderAscIdAsc(userId).stream()
            .map(h -> new HabitTodayResponse(
                h.getId(), h.getName(), h.getIcon(), h.getColor(), h.getTargetCount(),
                countOn(stats, h.getId(), today), streakOf(stats, h.getId(), today, h.getTargetCount())
            ))
            .toList();
    }

    @Transactional
    public HabitResponse create(Long userId, HabitRequest req) {
        Habit h = Habit.builder()
            .userId(userId)
            .name(req.name().trim())
            .icon(trimToNull(req.icon()) == null ? "✅" : req.icon().trim())
            .color(trimToNull(req.color()))
            .targetCount(normalizeTargetCount(req.targetCount(), 1))
            .sortOrder(req.sortOrder() == null ? 0 : req.sortOrder())
            .archived(false)
            .build();
        h = habitRepository.save(h);
        return toResponse(h, LocalDate.now(), Map.of());
    }

    /** 局部更新：只有非 null 字段会被写入 */
    @Transactional
    public HabitResponse update(Long userId, Long id, HabitUpdateRequest req) {
        Habit h = require(userId, id);
        if (req.name() != null) h.setName(req.name().trim());
        if (req.icon() != null) h.setIcon(req.icon().trim());
        if (req.color() != null) h.setColor(trimToNull(req.color()));
        if (req.targetCount() != null) h.setTargetCount(normalizeTargetCount(req.targetCount(), h.getTargetCount()));
        if (req.sortOrder() != null) h.setSortOrder(req.sortOrder());
        if (req.archived() != null) h.setArchived(req.archived());
        h = habitRepository.save(h);
        return toResponse(h, LocalDate.now(), loadStats(userId, LocalDate.now()));
    }

    /** 删除习惯，同时删除该习惯的全部打卡记录 */
    @Transactional
    public void delete(Long userId, Long id) {
        Habit h = require(userId, id);
        checkinRepository.deleteByHabitIdAndUserId(h.getId(), userId);
        habitRepository.delete(h);
    }

    /**
     * 打卡。
     * <p>ADD 累加（非幂等）；SET 覆盖（幂等）。</p>
     */
    @Transactional
    public HabitCheckinResponse checkin(Long userId, Long habitId, HabitCheckinRequest req) {
        Habit habit = require(userId, habitId);
        LocalDate today = LocalDate.now();
        LocalDate date = req.date() == null ? today : req.date();
        validateCheckDate(date, today);

        String mode = req.mode() == null || req.mode().isBlank()
            ? MODE_ADD : req.mode().trim().toUpperCase();
        if (!MODE_ADD.equals(mode) && !MODE_SET.equals(mode)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的打卡模式：" + req.mode());
        }

        Optional<HabitCheckin> existing = checkinRepository
            .findByHabitIdAndUserIdAndCheckDate(habitId, userId, date);

        HabitCheckin checkin;
        if (MODE_SET.equals(mode)) {
            if (req.count() == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "SET 模式必须提供 count");
            }
            if (req.count() < 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "count 不能为负数");
            }
            checkin = existing.orElseGet(() -> newCheckin(habitId, userId, date));
            checkin.setCount(req.count());
        } else {
            int delta = req.delta() == null ? 1 : req.delta();
            if (delta < 1) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "打卡增量必须大于 0");
            }
            checkin = existing.orElseGet(() -> newCheckin(habitId, userId, date));
            checkin.setCount(checkin.getCount() + delta);
        }

        checkin = checkinRepository.save(checkin);
        return new HabitCheckinResponse(habit.getId(), date.toString(), checkin.getCount(), mode);
    }

    /** 取消某天打卡（当天没有记录时静默返回） */
    @Transactional
    public void cancelCheckin(Long userId, Long habitId, LocalDate date) {
        Habit habit = require(userId, habitId);
        LocalDate today = LocalDate.now();
        LocalDate target = date == null ? today : date;
        validateCheckDate(target, today);
        checkinRepository.findByHabitIdAndUserIdAndCheckDate(habit.getId(), userId, target)
            .ifPresent(checkinRepository::delete);
    }

    /** 打卡日历：某月的打卡明细（只含有打卡的日期） */
    @Transactional(readOnly = true)
    public List<HabitCalendarEntry> calendar(Long userId, Long habitId, String month) {
        Habit habit = require(userId, habitId);
        YearMonth ym = parseMonth(month);
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();
        return checkinRepository
            .findByHabitIdAndUserIdAndCheckDateBetweenOrderByCheckDateAsc(habit.getId(), userId, from, to).stream()
            .map(c -> new HabitCalendarEntry(c.getCheckDate().toString(), c.getCount()))
            .toList();
    }

    /** 今日打卡汇总 */
    @Transactional(readOnly = true)
    public HabitSummaryResponse summary(Long userId) {
        LocalDate today = LocalDate.now();
        Map<Long, Map<LocalDate, Integer>> stats = loadStats(userId, today);
        List<Habit> active = habitRepository.findByUserIdAndArchivedFalseOrderBySortOrderAscIdAsc(userId);
        int done = 0;
        List<HabitSummaryResponse.Item> items = new java.util.ArrayList<>();
        for (Habit h : active) {
            int todayCount = countOn(stats, h.getId(), today);
            if (todayCount >= h.getTargetCount()) done++;
            items.add(new HabitSummaryResponse.Item(
                h.getId(), h.getName(), h.getIcon(),
                streakOf(stats, h.getId(), today, h.getTargetCount()),
                completionRateOf(stats, h.getId(), today, h.getTargetCount()),
                h.getTargetCount(), todayCount
            ));
        }
        return new HabitSummaryResponse(active.size(), done, items);
    }

    @Transactional(readOnly = true)
    public Habit require(Long userId, Long id) {
        return habitRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "习惯不存在"));
    }

    // ---------------------------------------------------------------- 内部实现

    /** 一次查出窗口内的全部打卡记录，按 habitId + 日期归拢，避免逐个习惯查库 */
    private Map<Long, Map<LocalDate, Integer>> loadStats(Long userId, LocalDate today) {
        List<HabitCheckin> all = checkinRepository
            .findByUserIdAndCheckDateBetweenOrderByCheckDateAsc(userId, today.minusDays(MAX_BACK_DAYS), today);
        Map<Long, Map<LocalDate, Integer>> stats = new HashMap<>();
        for (HabitCheckin c : all) {
            stats.computeIfAbsent(c.getHabitId(), k -> new HashMap<>())
                .merge(c.getCheckDate(), c.getCount(), Integer::sum);
        }
        return stats;
    }

    private HabitResponse toResponse(Habit h, LocalDate today, Map<Long, Map<LocalDate, Integer>> stats) {
        return new HabitResponse(
            h.getId(), h.getName(), h.getIcon(), h.getColor(), h.getTargetCount(), h.getSortOrder(),
            h.isArchived(),
            countOn(stats, h.getId(), today),
            streakOf(stats, h.getId(), today, h.getTargetCount()),
            completionRateOf(stats, h.getId(), today, h.getTargetCount()),
            h.getCreatedAt(), h.getUpdatedAt()
        );
    }

    private static int countOn(Map<Long, Map<LocalDate, Integer>> stats, Long habitId, LocalDate date) {
        Map<LocalDate, Integer> counts = stats.get(habitId);
        if (counts == null) return 0;
        return counts.getOrDefault(date, 0);
    }

    /** 连续达标天数：今天达标就从今天数起；今天没达标则从昨天数起（白天未打卡不算断签） */
    static int streakOf(Map<Long, Map<LocalDate, Integer>> stats, Long habitId, LocalDate today, int targetCount) {
        LocalDate cursor = today;
        if (!isDone(stats, habitId, cursor, targetCount)) {
            cursor = cursor.minusDays(1);
        }
        int streak = 0;
        while (isDone(stats, habitId, cursor, targetCount) && streak < MAX_BACK_DAYS) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    /** 最近 30 天达标天数 / 30，保留 4 位小数 */
    static double completionRateOf(Map<Long, Map<LocalDate, Integer>> stats, Long habitId, LocalDate today, int targetCount) {
        LocalDate from = today.minusDays(COMPLETION_WINDOW_DAYS - 1);
        int done = 0;
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            if (isDone(stats, habitId, d, targetCount)) done++;
        }
        return round4((double) done / COMPLETION_WINDOW_DAYS);
    }

    private static boolean isDone(Map<Long, Map<LocalDate, Integer>> stats, Long habitId, LocalDate date, int targetCount) {
        return countOn(stats, habitId, date) >= Math.max(MIN_TARGET_COUNT, targetCount);
    }

    static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    private HabitCheckin newCheckin(Long habitId, Long userId, LocalDate date) {
        return HabitCheckin.builder()
            .habitId(habitId)
            .userId(userId)
            .checkDate(date)
            .count(0)
            .build();
    }

    private static void validateCheckDate(LocalDate date, LocalDate today) {
        if (date.isAfter(today)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能给未来的日期打卡");
        }
        if (date.isBefore(today.minusDays(MAX_BACK_DAYS))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "打卡日期超出范围（仅支持最近 " + MAX_BACK_DAYS + " 天）");
        }
    }

    private static int normalizeTargetCount(Integer targetCount, int fallback) {
        if (targetCount == null) return fallback;
        if (targetCount < MIN_TARGET_COUNT || targetCount > MAX_TARGET_COUNT) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                "目标次数必须在 " + MIN_TARGET_COUNT + ".." + MAX_TARGET_COUNT + " 之间");
        }
        return targetCount;
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "月份不能为空（格式 yyyy-MM）");
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "月份格式不正确，应为 yyyy-MM");
        }
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
