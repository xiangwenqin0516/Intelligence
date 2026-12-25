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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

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
    /** 失败计数写入必须走独立 Bean，同类自调用会让 REQUIRES_NEW 失效（H2） */
    private final LoginAttemptService loginAttemptService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtUtil jwtUtil,
                       LoginAttemptService loginAttemptService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.loginAttemptService = loginAttemptService;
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
            // H2: 必须经独立 Bean 调用，REQUIRES_NEW 才会生效（外层随后的异常会把本事务回滚）
            loginAttemptService.recordFailure(user.getId());
            throw invalidCredentials();
        }

        // 登录成功：定向 SQL 重置失败计数 / 锁定时间 + 刷新 lastLoginAt。
        // 不能 save(user)：整行 flush 会并发覆盖失败请求经 REQUIRES_NEW 写入的计数（H11）。
        Instant now = Instant.now();
        userRepository.markLoginSuccess(user.getId(), now);
        // 持久化上下文已被 clear，下面的 setter 只影响本次响应
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);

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
        // M3: 令牌版本 +1 —— 已签发的旧 JWT（含泄露的那份）立即失效，用户需重新登录
        user.setTokenVersion(User.nextTokenVersion(user.getTokenVersion()));
        userRepository.save(user);
    }

    public UserDTO me(Long userId) {
        return userRepository.findById(userId)
            .map(UserDTO::from)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));
    }

    private BusinessException invalidCredentials() {
        return new BusinessException(ErrorCode.INVALID_CREDENTIALS,
            "Invalid username or password");
    }

    public record LoginResult(String token, UserDTO user) {}
}
