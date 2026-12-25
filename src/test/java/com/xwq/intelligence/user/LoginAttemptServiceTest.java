package com.xwq.intelligence.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link LoginAttemptService} 单元测试 —— 失败计数累加与达到阈值后的锁定。
 */
@ExtendWith(MockitoExtension.class)
class LoginAttemptServiceTest {

    @Mock private UserRepository userRepository;

    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        service = new LoginAttemptService(userRepository);
        ReflectionTestUtils.setField(service, "maxFailedAttempts", 5);
        ReflectionTestUtils.setField(service, "lockDurationMinutes", 15L);
    }

    private User user(int failedAttempts) {
        return User.builder()
            .id(1L)
            .username("alice")
            .passwordHash("$hash")
            .role(Role.USER)
            .status(1)
            .failedAttempts(failedAttempts)
            .build();
    }

    @Test
    void failure_increments_counter_and_saves() {
        User u = user(2);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(u));

        service.recordFailure(1L);

        assertEquals(3, u.getFailedAttempts());
        assertNull(u.getLockedUntil());
        verify(userRepository).save(u);
    }

    @Test
    void fifth_failure_locks_account_and_resets_counter() {
        User u = user(4);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(u));

        service.recordFailure(1L);

        assertNotNull(u.getLockedUntil());
        assertTrue(u.getLockedUntil().isAfter(Instant.now()));
        assertEquals(0, u.getFailedAttempts());
        verify(userRepository).save(u);
    }

    @Test
    void null_user_id_is_ignored() {
        service.recordFailure(null);
        verify(userRepository, never()).findByIdForUpdate(1L);
    }
}
