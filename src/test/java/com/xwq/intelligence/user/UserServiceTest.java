package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.user.dto.UpdateProfileRequest;
import com.xwq.intelligence.user.dto.UpdateUserRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * {@link UserService} 单元测试 —— 用户名 / 昵称修改。
 *
 * <p>覆盖三条业务规则：</p>
 * <ul>
 *   <li>用户名<b>全局唯一</b>：改成已被占用的名字 → {@code USER_ALREADY_EXISTS}；</li>
 *   <li>用户名<b>30 天内只允许改一次</b>：冷却期未到 → {@code USERNAME_CHANGE_TOO_FREQUENT}；</li>
 *   <li>昵称（displayName）<b>不受</b>改名频率限制，也不消耗改名机会。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceTest {

    private static final Long ADMIN_ID = 1L;
    private static final Long TARGET_ID = 3L;

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JdbcTemplate jdbcTemplate;

    private UserService service;
    private User target;

    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, passwordEncoder, jdbcTemplate);
        // 纯单元测试不走 Spring 容器，@Value 不会注入，这里手动补上冷却天数
        ReflectionTestUtils.setField(service, "usernameChangeIntervalDays", 30);
        target = User.builder()
            .id(TARGET_ID)
            .username("old_name")
            .passwordHash("$hash")
            .displayName("旧昵称")
            .role(Role.USER)
            .status(1)
            .failedAttempts(0)
            .build();
        lenient().when(userRepository.findById(TARGET_ID)).thenReturn(Optional.of(target));
        lenient().when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(userRepository.existsByUsernameAndIdNot(any(), any())).thenReturn(false);
    }

    @Test
    void update_display_name_only_does_not_touch_username() {
        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req(null, "新昵称"));

        assertEquals("新昵称", dto.displayName());
        assertEquals("old_name", dto.username());
        // 只改昵称不消耗改名机会
        assertNull(target.getUsernameChangedAt());
    }

    @Test
    void update_username_to_free_value_succeeds_and_records_change_time() {
        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req("new_name", null));

        assertEquals("new_name", dto.username());
        assertNotNull(target.getUsernameChangedAt());
    }

    @Test
    void update_username_to_duplicated_value_is_rejected() {
        when(userRepository.existsByUsernameAndIdNot("taken", TARGET_ID)).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.update(TARGET_ID, ADMIN_ID, req("taken", null)));
        assertEquals(ErrorCode.USER_ALREADY_EXISTS, ex.getCode());
        assertEquals("old_name", target.getUsername());
    }

    @Test
    void update_username_case_only_change_is_allowed() {
        // MySQL 用户名比较大小写不敏感：只改大小写时，唯一性校验必须排除自己那一行，
        // 否则会被误判成「用户名已被占用」。
        target.setUsername("Old_Name");

        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req("old_name", null));

        assertEquals("old_name", dto.username());
        assertNotNull(target.getUsernameChangedAt());
    }

    @Test
    void update_username_twice_within_30_days_is_rejected() {
        target.setUsernameChangedAt(Instant.now().minus(5, ChronoUnit.DAYS));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.update(TARGET_ID, ADMIN_ID, req("new_name", null)));
        assertEquals(ErrorCode.USERNAME_CHANGE_TOO_FREQUENT, ex.getCode());
        assertEquals("old_name", target.getUsername());
    }

    @Test
    void update_username_allowed_after_cooldown_expired() {
        target.setUsernameChangedAt(Instant.now().minus(31, ChronoUnit.DAYS));

        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req("new_name", null));
        assertEquals("new_name", dto.username());
    }

    @Test
    void update_with_same_username_is_noop_and_does_not_consume_chance() {
        Instant previous = Instant.now().minus(2, ChronoUnit.DAYS);
        target.setUsernameChangedAt(previous);

        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req("old_name", "昵称改了"));

        assertEquals("old_name", dto.username());
        assertEquals("昵称改了", dto.displayName());
        // 传了和当前一样的用户名 → 不算改名，不刷新冷却时间
        assertEquals(previous, target.getUsernameChangedAt());
    }

    @Test
    void update_with_null_username_keeps_current() {
        UserDTO dto = service.update(TARGET_ID, ADMIN_ID, req(null, null));
        assertEquals("old_name", dto.username());
        assertNull(target.getUsernameChangedAt());
    }

    @Test
    void update_username_to_duplicated_value_is_rejected_even_during_cooldown() {
        // 冷却期内 + 用户名又被占用：优先报「已被占用」——这个是硬约束，等冷却过去也不会变
        target.setUsernameChangedAt(Instant.now().minus(5, ChronoUnit.DAYS));
        when(userRepository.existsByUsernameAndIdNot("taken", TARGET_ID)).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.update(TARGET_ID, ADMIN_ID, req("taken", null)));
        assertEquals(ErrorCode.USER_ALREADY_EXISTS, ex.getCode());
    }

    // ---------- 自助修改（普通用户改自己）----------

    @Test
    void own_profile_can_change_nickname_and_username() {
        UserDTO dto = service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest("new_name", "我的昵称"));

        assertEquals("new_name", dto.username());
        assertEquals("我的昵称", dto.displayName());
        assertNotNull(target.getUsernameChangedAt());
    }

    @Test
    void own_profile_username_obeys_same_cooldown() {
        target.setUsernameChangedAt(Instant.now().minus(3, ChronoUnit.DAYS));

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest("new_name", null)));
        assertEquals(ErrorCode.USERNAME_CHANGE_TOO_FREQUENT, ex.getCode());
    }

    @Test
    void own_profile_username_must_be_unique() {
        when(userRepository.existsByUsernameAndIdNot("taken", TARGET_ID)).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest("taken", null)));
        assertEquals(ErrorCode.USER_ALREADY_EXISTS, ex.getCode());
    }

    @Test
    void own_profile_nickname_can_change_repeatedly() {
        service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest(null, "昵称一"));
        service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest(null, "昵称二"));

        assertEquals("昵称二", target.getDisplayName());
        // 只改昵称不消耗改名机会
        assertNull(target.getUsernameChangedAt());
    }

    @Test
    void own_profile_empty_nickname_falls_back_to_username() {
        service.updateOwnProfile(TARGET_ID, new UpdateProfileRequest(null, "   "));
        assertEquals("old_name", target.getDisplayName());
    }

    private UpdateUserRequest req(String username, String displayName) {
        return new UpdateUserRequest(username, null, displayName, null, null);
    }
}
