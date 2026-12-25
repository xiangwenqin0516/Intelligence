package com.xwq.intelligence.reminder;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.plan.TodoBoardService;
import com.xwq.intelligence.plan.dto.TodoBoardResponse;
import com.xwq.intelligence.reminder.dto.ReminderCandidate;
import com.xwq.intelligence.reminder.dto.ReminderConsumeResponse;
import com.xwq.intelligence.reminder.dto.ReminderPushCandidatesResponse;
import com.xwq.intelligence.reminder.dto.ReminderPushLogResponse;
import com.xwq.intelligence.reminder.dto.ReminderSubscribeResponse;
import com.xwq.intelligence.user.User;
import com.xwq.intelligence.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 提醒可推送化（F2a）。
 * <p>本迭代只做到「可推送化」的数据准备：候选列表、订阅授权额度、核销额度、推送记录查询。
 * <b>不引入调度</b>：项目当前没有调度基础设施，实际发送消息属于下一迭代的推送任务。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReminderService {

    /** 进入推送窗口的天数（含今天） */
    private static final int WINDOW_DAYS = 7;
    /** 订阅授权有效期（天） */
    private static final int QUOTA_VALID_DAYS = 7;
    /** 推送记录默认条数 */
    private static final int DEFAULT_LOG_LIMIT = 20;
    /** 推送记录最大条数 */
    private static final int MAX_LOG_LIMIT = 100;

    /** 授权状态 */
    private static final String STATUS_AVAILABLE = "AVAILABLE";
    private static final String STATUS_CONSUMED = "CONSUMED";

    private final TodoBoardService todoBoardService;
    private final ReminderSubscriptionRepository subscriptionRepository;
    private final ReminderPushLogRepository pushLogRepository;
    private final UserRepository userRepository;

    /**
     * 推送候选：取待办看板里「已逾期」或「7 天内到期」的条目，按剩余天数升序（逾期最前）。
     * <p>刻意用可写事务：{@code board()} 内部会物化到期的周期账单，若外层是只读事务，
     * Hibernate 会把 FlushMode 降成 MANUAL，导致这次物化不落库。</p>
     */
    @Transactional
    public ReminderPushCandidatesResponse pushCandidates(Long userId) {
        TodoBoardResponse board = todoBoardService.board(userId);
        List<ReminderCandidate> candidates = board.items().stream()
            .filter(i -> "OVERDUE".equals(i.status())
                || (i.daysLeft() != null && i.daysLeft() <= WINDOW_DAYS))
            .sorted(Comparator
                .comparingLong((TodoBoardResponse.Item i) -> i.daysLeft() == null ? Long.MAX_VALUE : i.daysLeft())
                .thenComparing(i -> i.title() == null ? "" : i.title()))
            .map(i -> new ReminderCandidate(
                i.source(), i.refId(), i.title(), i.subtitle(), i.dueDate(), i.daysLeft(),
                i.status(), i.category(), priorityOf(i)
            ))
            .toList();
        return new ReminderPushCandidatesResponse(candidates.size(), hasAvailableQuota(userId), candidates);
    }

    /**
     * 记一条可用授权。
     * <p>openid 只从服务端 {@code users.wx_openid} 取；未绑定微信直接报错。</p>
     */
    @Transactional
    public ReminderSubscribeResponse subscribe(Long userId, String templateId) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "用户不存在"));
        String openid = user.getWxOpenid();
        if (openid == null || openid.isBlank()) {
            throw new BusinessException(ErrorCode.WX_NOT_BOUND, "当前账号未绑定微信，无法接收提醒");
        }
        ReminderSubscription s = ReminderSubscription.builder()
            .userId(userId)
            .openid(openid.trim())
            .templateId(templateId.trim())
            .authorizedAt(Instant.now())
            .status(STATUS_AVAILABLE)
            .build();
        s = subscriptionRepository.save(s);
        return new ReminderSubscribeResponse(s.getId(), s.getTemplateId(), s.getStatus(), s.getAuthorizedAt());
    }

    /**
     * 核销一条可用授权（最早授权的那条）。没有可用授权时返回 consumed=false，不报错。
     */
    @Transactional
    public ReminderConsumeResponse consume(Long userId, String templateId) {
        String template = templateId == null ? "" : templateId.trim();
        Optional<ReminderSubscription> found = subscriptionRepository
            .findFirstByUserIdAndTemplateIdAndStatusOrderByAuthorizedAtAsc(userId, template, STATUS_AVAILABLE);
        if (found.isEmpty()) {
            return new ReminderConsumeResponse(false, template);
        }
        ReminderSubscription s = found.get();
        s.setStatus(STATUS_CONSUMED);
        s.setConsumedAt(Instant.now());
        subscriptionRepository.save(s);
        return new ReminderConsumeResponse(true, template);
    }

    /** 最近推送记录 */
    @Transactional(readOnly = true)
    public List<ReminderPushLogResponse> pushLog(Long userId, Integer limit) {
        int max = limit == null || limit <= 0 ? DEFAULT_LOG_LIMIT : Math.min(limit, MAX_LOG_LIMIT);
        return pushLogRepository.findByUserIdOrderByPushedAtDescIdDesc(userId, PageRequest.of(0, max)).stream()
            .map(l -> new ReminderPushLogResponse(
                l.getId(), l.getTemplateId(), l.getSourceType(), l.getSourceId(),
                l.getRemindAt(), l.getPayload(), l.getPushedAt()
            ))
            .toList();
    }

    /** 是否还有可用额度（授权时间在有效期内） */
    @Transactional(readOnly = true)
    public boolean hasAvailableQuota(Long userId) {
        return subscriptionRepository.existsByUserIdAndStatusAndAuthorizedAtAfter(
            userId, STATUS_AVAILABLE, Instant.now().minus(QUOTA_VALID_DAYS, ChronoUnit.DAYS));
    }

    /** 优先级：逾期=0，今天=1，7 天内=2 */
    static int priorityOf(TodoBoardResponse.Item item) {
        Long daysLeft = item.daysLeft();
        if ("OVERDUE".equals(item.status()) || (daysLeft != null && daysLeft < 0)) return 0;
        if (daysLeft != null && daysLeft == 0) return 1;
        return 2;
    }
}
