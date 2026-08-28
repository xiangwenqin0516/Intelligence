package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.security.JwtUtil;
import com.xwq.intelligence.user.dto.LoginRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * {@link AuthService} 单元测试 — 重点验证失败计数 + 锁定机制。
 *
 * <p>Bug 回归:修复前 {@code recordFailedLogin} 因事务回滚不会持久化,
 * 无论失败多少次都不会锁定。修复后失败计数与锁定时间应正确累加与生效。</p>
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;

    @InjectMocks private AuthService authService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authService, "maxFailedAttempts", 5);
        ReflectionTestUtils.setField(authService, "lockDurationMinutes", 15L);
    }

    private User user(String name, String hash, int failedAttempts, Instant lockedUntil, int status) {
        return User.builder()
            .id(1L)
            .username(name)
            .passwordHash(hash)
            .role(Role.USER)
            .status(status)
            .failedAttempts(failedAttempts)
            .lockedUntil(lockedUntil)
            .build();
    }

    @Test
    void login_failure_increments_counter() {
        User u = user("alice", "$hash", 0, null, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "wrong")));
        assertEquals(1, u.getFailedAttempts());
        assertNull(u.getLockedUntil());
        // 关键回归点:失败计数必须被 save
        verify(userRepository, atLeastOnce()).save(u);
    }

    @Test
    void login_locks_after_max_failures() {
        User u = user("alice", "$hash", 4, null, 1);  // 第 5 次失败将锁定
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "wrong")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS.getCode(), ex.getCode() == 0 ? 0 : ex.getCode(),
            "普通失败应报 INVALID_CREDENTIALS");
        // 达到阈值后 lockedUntil 应被设置
        assertNotNull(u.getLockedUntil());
        assertTrue(u.getLockedUntil().isAfter(Instant.now()));
    }

    @Test
    void login_when_locked_throws_account_locked() {
        Instant lockedUntil = Instant.now().plus(10, ChronoUnit.MINUTES);
        User u = user("alice", "$hash", 5, lockedUntil, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "any")));
        assertEquals(ErrorCode.ACCOUNT_LOCKED, ex.getCode());
    }

    @Test
    void login_clears_expired_lock_before_password_check() {
        // 锁定已过期但 lockedUntil 未清零 — 修复后应自动清空
        Instant expiredLock = Instant.now().minus(1, ChronoUnit.HOURS);
        User u = user("alice", "$hash", 5, expiredLock, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(true);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtUtil.generateToken(any(User.class))).thenReturn("jwt-token");

        authService.login(new LoginRequest("alice", "right"));
        // 过期锁定被清除 + 登录成功重置 failedAttempts
        assertNull(u.getLockedUntil());
        assertEquals(0, u.getFailedAttempts());
    }

    @Test
    void login_unknown_user_throws_invalid_credentials_no_enumeration() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());
        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("ghost", "any")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS, ex.getCode());
    }

    @Test
    void login_success_resets_counter() {
        User u = user("alice", "$hash", 3, null, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(true);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtUtil.generateToken(any(User.class))).thenReturn("jwt-token");

        authService.login(new LoginRequest("alice", "right"));
        assertEquals(0, u.getFailedAttempts());
        assertNotNull(u.getLastLoginAt());
    }
}