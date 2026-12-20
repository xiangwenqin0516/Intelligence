package com.xwq.intelligence.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 微信绑定审计写入。
 *
 * <p>用 {@link Propagation#REQUIRES_NEW} 独立事务：绑定失败时外层事务会回滚，
 * 但「谁在什么时候试图绑定」这条记录必须留下来；反之审计写失败也不能连累主流程。</p>
 */
@Service
public class WxBindAuditService {

    private static final Logger log = LoggerFactory.getLogger(WxBindAuditService.class);

    private final WxBindLogRepository repository;

    public WxBindAuditService(WxBindLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long userId, String openid, String action, String result,
                       String reason, WxRequestContext ctx) {
        try {
            WxRequestContext c = ctx == null ? WxRequestContext.unknown() : ctx;
            repository.save(WxBindLog.builder()
                .userId(userId)
                .wxOpenid(openid)
                .action(action)
                .result(result)
                .reason(truncate(reason, 200))
                .source(c.source())
                .ip(truncate(c.ip(), 64))
                .userAgent(truncate(c.userAgent(), 255))
                .build());
        } catch (Exception e) {
            // 审计写不进去也不能影响绑定主流程
            log.error("WX_BIND_AUDIT_FAILED: action={}, result={}, userId={}, reason={}",
                action, result, userId, e.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
