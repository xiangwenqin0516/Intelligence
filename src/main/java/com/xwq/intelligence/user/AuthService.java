package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.security.JwtUtil;
import com.xwq.intelligence.user.dto.ChangePasswordRequest;
import com.xwq.intelligence.user.dto.LoginRequest;
import com.xwq.intelligence.user.dto.RegisterRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 认证服务：注册 / 登录 / 改密 / 获取当前用户。
 * <p>登录失败计数 + 5 次锁定 15 分钟。</p>
 * <p>登录接口不区分"用户不存在"与"密码错"，防账号枚举。</p>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Value("${app.security.max-failed-attempts:5}")
    private int maxFailedAttempts;

    @Value("${app.security.lock-duration-minutes:15}")
    private long lockDurationMinutes;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    @Transactional
    public LoginResult register(RegisterRequest req) {
        if (userRepository.existsByUsername(req.username())) {
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS, "Username already exists");
        }
        // 首注册用户自动为 ADMIN
        boolean isFirstUser = userRepository.count() == 0;
        log.info("REGISTER: username={}, isFirstUser={}, willAssignRole={}",
            req.username(), isFirstUser, isFirstUser ? Role.ADMIN : Role.USER);
        User user = User.builder()
            .username(req.username())
            .passwordHash(passwordEncoder.encode(req.password()))
            .email(req.email())
            .displayName(req.displayName() != null ? req.displayName() : req.username())
            .role(isFirstUser ? Role.ADMIN : Role.USER)
            .status(1)
            .failedAttempts(0)
            .build();
        user = userRepository.save(user);
        return new LoginResult(jwtUtil.generateToken(user), UserDTO.from(user));
    }

    @Transactional
    public LoginResult login(LoginRequest req) {
        User user = userRepository.findByUsername(req.username())
            .orElseThrow(this::invalidCredentials);

        log.info("LOGIN: userId={}, username={}, role={}, status={}",
            user.getId(), user.getUsername(), user.getRole(), user.getStatus());

        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            throw new BusinessException(ErrorCode.ACCOUNT_LOCKED,
                "Account is locked, try again later");
        }
        // 修正:过期锁定及时清理,避免 failedAttempts 与 lockedUntil 不一致导致的"自然延长锁定"
        if (user.getLockedUntil() != null) {
            user.setLockedUntil(null);
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account is disabled");
        }
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            recordFailedLogin(user);
            throw invalidCredentials();
        }

        // 登录成功：重置失败计数
        if (user.getFailedAttempts() != null && user.getFailedAttempts() > 0) {
            user.setFailedAttempts(0);
            user.setLockedUntil(null);
        }
        user.setLastLoginAt(Instant.now());
        user = userRepository.save(user);

        return new LoginResult(jwtUtil.generateToken(user), UserDTO.from(user));
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest req) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));
        if (!passwordEncoder.matches(req.oldPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.OLD_PASSWORD_MISMATCH, "Old password incorrect");
        }
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userRepository.save(user);
    }

    public UserDTO me(Long userId) {
        return userRepository.findById(userId)
            .map(UserDTO::from)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));
    }

    /**
     * 记录一次登录失败。
     * <p>
     * 使用 {@link Propagation#REQUIRES_NEW} 开启独立事务,确保失败计数与锁定时间
     * 在外层事务因 {@link com.xwq.intelligence.common.BusinessException} 回滚时仍然持久化。
     * 修正前:本方法被 {@link #login} 在异常抛出前调用,而外层事务在 RuntimeException 上回滚,
     * 导致失败计数被一并回滚,锁定机制完全失效。
     * </p>
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedLogin(User user) {
        int attempts = (user.getFailedAttempts() == null ? 0 : user.getFailedAttempts()) + 1;
        user.setFailedAttempts(attempts);
        if (attempts >= maxFailedAttempts) {
            user.setLockedUntil(Instant.now().plus(lockDurationMinutes, ChronoUnit.MINUTES));
            user.setFailedAttempts(0);
        }
        userRepository.save(user);
    }

    private BusinessException invalidCredentials() {
        return new BusinessException(ErrorCode.INVALID_CREDENTIALS,
            "Invalid username or password");
    }

    public record LoginResult(String token, UserDTO user) {}
}
