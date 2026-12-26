package com.xwq.intelligence.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    /**
     * 判断用户名是否被<b>其他</b>用户占用。
     *
     * <p>MySQL 的 {@code utf8mb4_unicode_ci} 排序规则是<b>大小写不敏感</b>的，
     * 所以 {@code existsByUsername("alice")} 会命中当前用户自己的 "Alice" 那一行，
     * 导致「只改大小写」被误判成重名。改名时必须排除自己这一行。</p>
     */
    boolean existsByUsernameAndIdNot(String username, Long id);

    /** 按微信 openid 查找已绑定微信的账号 */
    Optional<User> findByWxOpenid(String wxOpenid);

    boolean existsByWxOpenid(String wxOpenid);

    long countByRole(Role role);

    /** 统计指定角色下、排除某个 id 的用户数。用于"最后一个 ADMIN"边界检查。 */
    long countByRoleAndIdNot(Role role, Long id);

    /**
     * 行锁读取（SELECT ... FOR UPDATE）。用于登录失败计数等读-改-写场景，
     * 避免并发失败请求互相覆盖计数（H11）。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    /**
     * 登录成功的定向更新：清零失败计数 / 锁定时间并刷新 lastLoginAt。
     *
     * <p>不再整行 {@code save(user)}：Hibernate 默认 flush 会更新所有列，
     * 可能把并发失败请求经 REQUIRES_NEW 写入的 failed_attempts / locked_until 覆盖回旧值。
     * {@code clearAutomatically = true} 让持久化上下文里的旧实体转为游离态，
     * 之后对实体的仅用于响应展示的 setter 不会写库。</p>
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE User u SET u.failedAttempts = 0, u.lockedUntil = null, u.lastLoginAt = :now " +
        "WHERE u.id = :id")
    int markLoginSuccess(@Param("id") Long id, @Param("now") Instant now);
}
