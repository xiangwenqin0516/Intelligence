package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.user.dto.CreateUserRequest;
import com.xwq.intelligence.user.dto.UpdateUserRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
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
        // 修正 #13:ensureNotSelf 只在最外层调用一次,不再在 status 分支重复调用。
        ensureNotSelf(id, currentUserId, "update");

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
            user.setStatus(0);
        } else if (req.status() != null) {
            user.setStatus(req.status());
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
        userRepository.save(user);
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
