package com.xwq.intelligence.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 登录失败计数 / 锁定写入。
 *
 * <h3>为什么必须独立成 Bean（H2）</h3>
 * <p>原先 {@code recordFailedLogin} 是 {@code AuthService} 自己的方法，在 {@code login()} 里通过
 * {@code this.recordFailedLogin(user)} 调用 —— 同类自调用绕过了 Spring 代理，
 * 方法上声明的 {@code REQUIRES_NEW} 完全不生效：它加入外层事务，随后外层抛出的
 * {@code BusinessException} 让整个事务回滚，失败计数与锁定时间一并丢失，
 * "失败 5 次锁 15 分钟"形同虚设（实测连错 7 次 failed_attempts 恒为 0）。</p>
 *
 * <p>拆成独立 Bean 后，调用必经代理，{@code REQUIRES_NEW} 才会真正开启一个独立物理事务，
 * 在外层事务回滚后依然提交。参考同仓库 {@link WxBindAuditService} 的正确做法。</p>
 *
 * <p>另一个容易忽略的点：新事务里必须<b>重新按 id 读取用户</b>，不能直接用外层事务里的
 * 托管实体保存 —— 那个实体绑定在外层 Session 上，跨事务保存会生成游离对象合并或
 * 与外层回滚语义冲突。</p>
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final UserRepository userRepository;

    @Value("${app.security.max-failed-attempts:5}")
    private int maxFailedAttempts;

    @Value("${app.security.lock-duration-minutes:15}")
    private long lockDurationMinutes;

    public LoginAttemptService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * 记录一次登录失败：计数 +1；达到上限则锁定并清零计数。
     * <p>独立事务（REQUIRES_NEW）：外层 {@code login()} 因抛异常回滚时，这里的写入依然生效。</p>
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(Long userId) {
        if (userId == null) {
            return;
        }
        // H11: 行锁读取，串行化并发失败请求的读-改-写，避免计数（或锁定）互相覆盖
        userRepository.findByIdForUpdate(userId).ifPresent(user -> {
            int attempts = (user.getFailedAttempts() == null ? 0 : user.getFailedAttempts()) + 1;
            boolean locked = attempts >= maxFailedAttempts;
            if (locked) {
                user.setLockedUntil(Instant.now().plus(lockDurationMinutes, ChronoUnit.MINUTES));
                user.setFailedAttempts(0);
            } else {
                user.setFailedAttempts(attempts);
            }
            userRepository.save(user);
            log.info("LOGIN_FAIL: userId={}, attempts={}, locked={}, lockedUntil={}",
                userId, locked ? 0 : attempts, locked, user.getLockedUntil());
        });
    }
}
