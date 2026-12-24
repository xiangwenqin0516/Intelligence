package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.plan.dto.TodoItemRequest;
import com.xwq.intelligence.plan.dto.TodoItemResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 待办事项 CRUD + 完成（周期性事项自动推期）。
 */
@Service
@RequiredArgsConstructor
public class TodoService {

    private static final Set<String> CATEGORIES = Set.of("DOC", "VEHICLE", "BILL", "SUBSCRIPTION", "OTHER");
    private static final Set<String> REPEATS = Set.of("NONE", "MONTHLY", "YEARLY");

    private final TodoItemRepository repository;

    @Transactional(readOnly = true)
    public List<TodoItemResponse> list(Long userId) {
        return repository.findByUserIdOrderByDueDateAscIdAsc(userId).stream().map(this::toResponse).toList();
    }

    /** 供待办看板聚合使用 */
    @Transactional(readOnly = true)
    public List<TodoItem> entities(Long userId) {
        return repository.findByUserIdOrderByDueDateAscIdAsc(userId);
    }

    @Transactional
    public TodoItemResponse create(Long userId, TodoItemRequest req) {
        TodoItem t = TodoItem.builder()
            .userId(userId)
            .title(req.title().trim())
            .note(trimToNull(req.note()))
            .dueDate(req.dueDate())
            .category(normalizeCategory(req.category()))
            .repeatType(normalizeRepeat(req.repeatType()))
            .remindDays(normalizeRemindDays(req.remindDays()))
            .done(false)
            .build();
        return toResponse(repository.save(t));
    }

    @Transactional
    public TodoItemResponse update(Long userId, Long id, TodoItemRequest req) {
        TodoItem t = require(userId, id);
        t.setTitle(req.title().trim());
        t.setNote(trimToNull(req.note()));
        t.setDueDate(req.dueDate());
        t.setCategory(normalizeCategory(req.category()));
        t.setRepeatType(normalizeRepeat(req.repeatType()));
        t.setRemindDays(normalizeRemindDays(req.remindDays()));
        return toResponse(repository.save(t));
    }

    /**
     * 完成一条待办。
     * <p>周期事项（每月/每年）不标记完成，而是把到期日推到下一个未来日期；一次性事项标记 done。</p>
     */
    @Transactional
    public TodoItemResponse complete(Long userId, Long id) {
        TodoItem t = require(userId, id);
        String repeat = normalizeRepeat(t.getRepeatType());
        if ("MONTHLY".equals(repeat) || "YEARLY".equals(repeat)) {
            LocalDate next = "YEARLY".equals(repeat) ? t.getDueDate().plusYears(1) : t.getDueDate().plusMonths(1);
            LocalDate today = LocalDate.now();
            int guard = 0;
            while (!next.isAfter(today) && guard++ < 240) {
                next = "YEARLY".equals(repeat) ? next.plusYears(1) : next.plusMonths(1);
            }
            t.setDueDate(next);
            t.setDone(false);
            t.setDoneAt(null);
        } else {
            t.setDone(true);
            t.setDoneAt(Instant.now());
        }
        return toResponse(repository.save(t));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(require(userId, id));
    }

    @Transactional(readOnly = true)
    public TodoItem require(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.TODO_NOT_FOUND, "待办不存在"));
    }

    public TodoItemResponse toResponse(TodoItem t) {
        LocalDate today = LocalDate.now();
        long days = ChronoUnit.DAYS.between(today, t.getDueDate());
        return new TodoItemResponse(
            t.getId(), t.getTitle(), t.getNote(), t.getDueDate(), t.getCategory(), t.getRepeatType(),
            t.getRemindDays(), t.isDone(), t.getDoneAt(), days, statusOf(days, t.getRemindDays())
        );
    }

    /** OVERDUE / SOON / OK */
    public static String statusOf(long daysLeft, int remindDays) {
        if (daysLeft < 0) return "OVERDUE";
        if (daysLeft <= remindDays) return "SOON";
        return "OK";
    }

    private static String normalizeCategory(String category) {
        if (category == null || category.isBlank()) return "OTHER";
        String c = category.trim().toUpperCase();
        return CATEGORIES.contains(c) ? c : "OTHER";
    }

    private static String normalizeRepeat(String repeat) {
        if (repeat == null || repeat.isBlank()) return "NONE";
        String r = repeat.trim().toUpperCase();
        return REPEATS.contains(r) ? r : "NONE";
    }

    private static int normalizeRemindDays(Integer remindDays) {
        if (remindDays == null) return 7;
        return Math.max(0, Math.min(365, remindDays));
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
