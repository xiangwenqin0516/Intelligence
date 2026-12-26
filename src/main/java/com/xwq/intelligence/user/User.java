package com.xwq.intelligence.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * 用户实体。
 * <ul>
 *   <li>username 明文存储</li>
 *   <li>passwordHash 存 BCrypt 哈希</li>
 *   <li>role 决定权限</li>
 *   <li>status: 1 启用 / 0 禁用</li>
 *   <li>failedAttempts + lockedUntil: 登录失败锁定</li>
 * </ul>
 */
@Entity
@Table(
    name = "users",
    uniqueConstraints = @UniqueConstraint(name = "uk_users_username", columnNames = "username")
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(length = 100)
    private String email;

    @Column(name = "display_name", length = 100)
    private String displayName;

    /**
     * 微信 openid（小程序用户唯一标识）。
     * <p>为空表示该账号未绑定微信。</p>
     *
     * <p><b>唯一性由数据库保证</b>：{@code uk_users_wx_openid} 唯一索引由
     * {@code deploy/sql/2026-12-20-wx-binding.sql} 手工创建（MySQL 唯一索引允许多个 NULL，
     * 不会误伤未绑定账号）。这里刻意<b>不</b>声明 {@code unique = true}，避免 Hibernate
     * 在 {@code ddl-auto=update} 下尝试重建索引；服务层的 {@code existsByWxOpenid}
     * 只做前置快速失败，并发下的最终一致性交给唯一索引。</p>
     */
    @Column(name = "wx_openid", length = 64)
    private String wxOpenid;

    /**
     * 微信 unionid（同一开放平台账号下跨应用的用户标识）。
     * <p>只有小程序已绑定微信开放平台时，{@code jscode2session} 才会返回该字段；
     * 当前小程序未绑定开放平台（实测响应里没有 unionid），因此该列长期为 NULL，
     * 属于为将来预留的字段。写入策略是「有则存、无则跳过」，绑定开放平台后无需改代码。</p>
     */
    @Column(name = "wx_unionid", length = 64)
    private String wxUnionid;

    /** 微信绑定时间（解绑时清空） */
    @Column(name = "wx_bound_at")
    private Instant wxBoundAt;

    /**
     * 最近一次修改用户名的时刻。
     *
     * <p>业务规则：<b>30 天内只允许修改一次用户名</b>。空表示从未改过（即随时可以改第一次）。
     * 每次真正改名（用户名与当前值不同）时写入当前时间，用于计算下次可修改时间。
     * 只改昵称（displayName）不受这个限制，也不写这个字段。</p>
     */
    @Column(name = "username_changed_at")
    private Instant usernameChangedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false)
    private Integer status;

    @Column(name = "failed_attempts", nullable = false)
    private Integer failedAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /**
     * 令牌版本号（M3）。
     * <p>JWT 里带 {@code ver} 声明，鉴权时与该列比对；改密 / 管理员重置密码时自增，
     * 已签发的旧 token 立刻失效（改密即止损，不必等 24h 过期）。</p>
     * <p>列声明为可空是为了让 {@code ddl-auto=update} 在已有数据的表上平滑加列，
     * 历史行与旧 token 都按 0 处理，升级当次不会把所有人踢下线。</p>
     */
    @Column(name = "token_version")
    @Builder.Default
    private Integer tokenVersion = 0;

    /** 归一化版本号：null 视作 0。 */
    public static int versionOf(Integer tokenVersion) {
        return tokenVersion == null ? 0 : tokenVersion;
    }

    /** 下一次版本号（改密 / 重置密码后调用，使旧 JWT 失效）。 */
    public static int nextTokenVersion(Integer current) {
        return versionOf(current) + 1;
    }

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
