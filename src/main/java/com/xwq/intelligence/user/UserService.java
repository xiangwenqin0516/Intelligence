package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.user.dto.CreateUserRequest;
import com.xwq.intelligence.user.dto.UpdateProfileRequest;
import com.xwq.intelligence.user.dto.UpdateUserRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 用户管理 Service(仅管理员)。
 * <p>边界规则:</p>
 * <ul>
 *   <li>不能删除最后一个 ADMIN</li>
 *   <li>不能降级最后一个 ADMIN</li>
 *   <li>不能删除/禁用自己</li>
 * </ul>
 */
@Service
public class UserService {

    /**
     * 带 {@code user_id} 的业务表（M2）。删用户时必须一并清掉，否则保管箱密文、
     * 账目、车辆、费用等全成孤儿数据永久残留。
     * <p>这里刻意用表名常量 + JdbcTemplate 而不是注入各模块的 Repository：
     * 一来 user 包不应该反向依赖 vault/ledger/fuel/expense 包，
     * 二来删除只按 user_id 等值匹配，不涉及拼接用户输入。
     * 新增带 user_id 的表时记得补进这个清单。</p>
     */
    private static final List<String> USER_OWNED_TABLES = List.of(
        "vault_items",
        "vault_apps",
        "ledger_entries",
        "ledger_budgets",
        "ledger_categories",
        "ledger_accounts",
        "fuel_records",
        "vehicles",
        "expenses",
        "expense_categories",
        "user_group_members",
        // H4: 以下 5 张表同样带 user_id，删用户时必须一并清理（此前遗漏会留下孤儿数据）
        "todo_items",
        "recurring_bills",
        "maintenance_plans",
        "subscriptions",
        "doc_cards",
        // F1 习惯打卡 + F2a 提醒推送化：同样带 user_id，删用户时必须一并清理
        "habits",
        "habit_checkins",
        "reminder_push_log",
        "reminder_subscriptions",
        // 保管箱自定义密钥配置：同样带 user_id，删用户时必须一并清理
        "vault_user_keys"
    );

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    /**
     * 用户名修改冷却天数：默认 30 天，即<b>一个月内只允许修改一次用户名</b>。
     * <p>可通过配置 {@code app.user.username-change-interval-days} 调整；
     * 设为 0 表示不限制（仅用于测试）。</p>
     */
    @Value("${app.user.username-change-interval-days:30}")
    private int usernameChangeIntervalDays;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JdbcTemplate jdbcTemplate) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public Page<UserDTO> list(Pageable pageable) {
        return userRepository.findAll(pageable).map(UserDTO::from);
    }

    @Transactional(readOnly = true)
    public UserDTO getById(Long id) {
        return userRepository.findById(id)
            .map(UserDTO::from)
            .orElseThrow(notFound());
    }

    @Transactional
    public UserDTO create(CreateUserRequest req) {
        if (userRepository.existsByUsername(req.username())) {
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS, "Username already exists");
        }
        User user = User.builder()
            .username(req.username())
            .passwordHash(passwordEncoder.encode(req.password()))
            .email(req.email())
            .displayName(req.displayName() != null ? req.displayName() : req.username())
            .role(req.role())
            .status(req.status() != null ? req.status() : 1)
            .failedAttempts(0)
            .build();
        user = userRepository.save(user);
        return UserDTO.from(user);
    }

    @Transactional
    public UserDTO update(Long id, Long currentUserId, UpdateUserRequest req) {
        User user = userRepository.findById(id).orElseThrow(notFound());
        // 修正 #13: 不再整体禁止管理员修改自己的资料（邮箱/显示名等）；
        // 只拦截会把自己锁在门外的操作：禁用自己、降级最后一个管理员。
        boolean self = id.equals(currentUserId);

        // 用户名：全局唯一 + 30 天内只允许改一次
        if (req.username() != null) {
            applyUsernameChange(user, req.username().trim());
        }
        if (req.email() != null) user.setEmail(req.email());
        if (req.displayName() != null) user.setDisplayName(req.displayName());

        // 降级 ADMIN → USER:必须是最后一个管理员时禁止
        if (req.role() != null && req.role() != user.getRole() && user.getRole() == Role.ADMIN) {
            ensureNotLastAdmin(id);
            user.setRole(req.role());
        } else if (req.role() != null) {
            user.setRole(req.role());
        }

        // 禁用自己:禁止
        if (req.status() != null && req.status() == 0) {
            if (self) {
                throw new BusinessException(ErrorCode.CANNOT_DELETE_SELF,
                    "Cannot disable yourself");
            }
            user.setStatus(0);
        } else if (req.status() != null) {
            user.setStatus(req.status());
        }

        return UserDTO.from(userRepository.save(user));
    }

    /**
     * 用户修改<b>自己</b>的昵称与用户名。
     *
     * <p>规则与管理员改别人时一致：用户名全局唯一 + 30 天内只允许改一次；昵称不限次数。
     * 但普通用户改不了自己的角色与启用状态——那两个字段不在本方法的入参里。</p>
     */
    @Transactional
    public UserDTO updateOwnProfile(Long userId, UpdateProfileRequest req) {
        User user = userRepository.findById(userId).orElseThrow(notFound());
        if (req.username() != null) {
            applyUsernameChange(user, req.username().trim());
        }
        if (req.displayName() != null) {
            String nickname = req.displayName().trim();
            user.setDisplayName(nickname.isEmpty() ? user.getUsername() : nickname);
        }
        return UserDTO.from(userRepository.save(user));
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        User user = userRepository.findById(id).orElseThrow(notFound());
        ensureNotSelf(id, currentUserId, "delete");
        if (user.getRole() == Role.ADMIN) {
            ensureNotLastAdmin(id);
        }
        // M2: 先清业务数据再删用户（同一事务，要么全成功要么全回滚）
        for (String table : USER_OWNED_TABLES) {
            jdbcTemplate.update("DELETE FROM " + table + " WHERE user_id = ?", id);
        }
        // wx_bind_logs 属审计日志，刻意保留（用户已删时其 user_id 作为历史记录存在）
        userRepository.delete(user);
    }

    @Transactional
    public UserDTO unlock(Long id) {
        User user = userRepository.findById(id).orElseThrow(notFound());
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        return UserDTO.from(userRepository.save(user));
    }

    /**
     * 管理员重置指定用户的密码（不需要旧密码）。
     * <p>允许重置自己：系统只有一个 ADMIN 时，管理员忘了密码只能靠这条路径自救，
     * 所以这里刻意不做 {@code ensureNotSelf} 检查。</p>
     * <p>顺带解除登录失败锁定，否则用户拿到新密码仍可能因 lockedUntil 被拒。</p>
     */
    @Transactional
    public void resetPassword(Long id, String newPassword) {
        User user = userRepository.findById(id).orElseThrow(notFound());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        // M3: 管理员重置密码同样要让该用户已签发的 token 失效
        user.setTokenVersion(User.nextTokenVersion(user.getTokenVersion()));
        userRepository.save(user);
    }

    /**
     * 应用「修改用户名」：全局唯一 + 一个月只允许改一次。
     *
     * <ul>
     *   <li><b>与当前值相同</b>：视为没改，既不查唯一性，也不消耗一次改名机会；</li>
     *   <li><b>冷却期</b>：上次改名后的 {@code usernameChangeIntervalDays} 天内不允许再改，
     *       报 {@link ErrorCode#USERNAME_CHANGE_TOO_FREQUENT}，并把下次可改时间带给客户端；</li>
     *   <li><b>全局唯一</b>：先做前置快速失败（提示更友好），
     *       并发下的最终一致性交给数据库唯一索引 {@code uk_users_username}。</li>
     * </ul>
     */
    private void applyUsernameChange(User user, String newUsername) {
        if (newUsername.equals(user.getUsername())) {
            return;
        }
        // 先查唯一性：用户名被占用是硬约束，等冷却期过去也不会变，
        // 先报「已被占用」比先报「冷却中」更省事（后者得改两次才知道最终结果）。
        // 注意排除自己那一行：MySQL 的用户名比较大小写不敏感，
        // 不排除的话「只改大小写」会被误判成重名。
        if (userRepository.existsByUsernameAndIdNot(newUsername, user.getId())) {
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS, "用户名已被占用");
        }
        Instant lastChanged = user.getUsernameChangedAt();
        if (lastChanged != null && usernameChangeIntervalDays > 0) {
            Instant nextAllowed = lastChanged.plus(usernameChangeIntervalDays, ChronoUnit.DAYS);
            if (Instant.now().isBefore(nextAllowed)) {
                throw new BusinessException(ErrorCode.USERNAME_CHANGE_TOO_FREQUENT,
                    "用户名 " + usernameChangeIntervalDays + " 天内只能修改一次，下次可修改时间："
                        + formatLocal(nextAllowed));
            }
        }
        user.setUsername(newUsername);
        user.setUsernameChangedAt(Instant.now());
    }

    /** 把 Instant 格式成本地时区的「yyyy-MM-dd HH:mm」，用于给用户看的提示文案。 */
    private static String formatLocal(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private void ensureNotSelf(Long targetId, Long currentId, String action) {
        if (targetId.equals(currentId)) {
            throw new BusinessException(ErrorCode.CANNOT_DELETE_SELF,
                "Cannot " + action + " yourself");
        }
    }

    /**
     * 修正 #14:排除目标管理员本身后,统计剩余 ADMIN 数。
     * <p>修正前 countByRole 没排除自己,逻辑虽不会出错(因为 ADMIN 删自己会被 ensureNotSelf 拦住),
     * 但当 targetId 传入其他 ADMIN 时,统计包含 targetId 不正确(应该统计"删完之后还剩几个")。
     * 现在改为排除 targetId。</p>
     */
    private void ensureNotLastAdmin(Long adminId) {
        long otherAdmins = userRepository.countByRoleAndIdNot(Role.ADMIN, adminId);
        if (otherAdmins == 0) {
            throw new BusinessException(ErrorCode.CANNOT_DELETE_LAST_ADMIN,
                "Cannot remove/demote the last admin");
        }
    }

    private static java.util.function.Supplier<BusinessException> notFound() {
        return () -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found");
    }
}
