package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.security.JwtUtil;
import com.xwq.intelligence.user.dto.LoginRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AuthService} 单元测试 —— 登录失败计数 / 锁定机制。
 *
 * <p>失败计数与锁定写入在 {@link LoginAttemptService}（独立 Bean + REQUIRES_NEW 事务），
 * 对应测试见 {@link LoginAttemptServiceTest}；这里验证 AuthService 正确委托的调用点与
 * 登录成功 / 锁定态的判定。</p>
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private LoginAttemptService loginAttemptService;

    @InjectMocks private AuthService authService;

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
    void login_failure_records_attempt_via_separate_bean() {
        User u = user("alice", "$hash", 0, null, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "wrong")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS, ex.getCode());
        // 关键回归点: 失败计数必须交给独立 Bean（REQUIRES_NEW 才会生效）
        verify(loginAttemptService).recordFailure(1L);
        verify(userRepository, never()).markLoginSuccess(any(), any());
    }

    @Test
    void login_fifth_failure_still_reports_invalid_credentials_and_delegates_lock() {
        User u = user("alice", "$hash", 4, null, 1);  // 第 5 次失败将锁定（由 LoginAttemptService 完成）
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "wrong")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS, ex.getCode(),
            "普通失败应报 INVALID_CREDENTIALS");
        verify(loginAttemptService).recordFailure(1L);
    }

    @Test
    void login_when_locked_throws_account_locked() {
        Instant lockedUntil = Instant.now().plus(10, ChronoUnit.MINUTES);
        User u = user("alice", "$hash", 5, lockedUntil, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("alice", "any")));
        assertEquals(ErrorCode.ACCOUNT_LOCKED, ex.getCode());
        verify(loginAttemptService, never()).recordFailure(any());
    }

    @Test
    void login_clears_expired_lock_before_password_check() {
        // 锁定已过期但 lockedUntil 未清零 — 修复后应自动清空
        Instant expiredLock = Instant.now().minus(1, ChronoUnit.HOURS);
        User u = user("alice", "$hash", 5, expiredLock, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(true);
        when(jwtUtil.generateToken(any(User.class))).thenReturn("jwt-token");

        authService.login(new LoginRequest("alice", "right"));
        // 过期锁定被清除 + 登录成功重置 failedAttempts
        assertNull(u.getLockedUntil());
        assertEquals(0, u.getFailedAttempts());
        verify(userRepository).markLoginSuccess(eq(1L), any(Instant.class));
    }

    @Test
    void login_unknown_user_throws_invalid_credentials_no_enumeration() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());
        BusinessException ex = assertThrows(BusinessException.class,
            () -> authService.login(new LoginRequest("ghost", "any")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS, ex.getCode());
        verify(loginAttemptService, never()).recordFailure(any());
    }

    @Test
    void login_success_resets_counter() {
        User u = user("alice", "$hash", 3, null, 1);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(true);
        when(jwtUtil.generateToken(any(User.class))).thenReturn("jwt-token");

        AuthService.LoginResult result = authService.login(new LoginRequest("alice", "right"));
        assertEquals("jwt-token", result.token());
        assertEquals(0, u.getFailedAttempts());
        assertNotNull(u.getLastLoginAt());
        verify(userRepository).markLoginSuccess(eq(1L), any(Instant.class));
        // 成功路径不再整行 save 实体（避免覆盖并发失败计数）
        verify(userRepository, never()).save(any(User.class));
    }
}
