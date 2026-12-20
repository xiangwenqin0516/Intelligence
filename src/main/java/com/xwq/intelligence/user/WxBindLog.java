package com.xwq.intelligence.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * 微信绑定 / 解绑审计日志。
 *
 * <p>绑定关系是账号的持久化接管通道（拿到 openid 就能免密登录），
 * 因此每一次绑定、解绑、注册都要留痕，便于事后追溯「这个微信号是什么时候、 从哪个端、
 * 用哪个 IP 绑到哪个账号上的」。</p>
 *
 * <p>刻意<b>不</b>对 {@code users} 建外键：审计表要能记录失败的尝试（此时可能还没有 user_id），
 * 也避免删除用户时被审计记录挡住。</p>
 */
@Entity
@Table(
    name = "wx_bind_logs",
    indexes = {
        @Index(name = "idx_wx_bind_logs_user", columnList = "user_id"),
        @Index(name = "idx_wx_bind_logs_created", columnList = "created_at")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WxBindLog {

    /** 绑定 */
    public static final String ACTION_BIND = "BIND";
    /** 解绑 */
    public static final String ACTION_UNBIND = "UNBIND";
    /** 微信注册新账号并绑定 */
    public static final String ACTION_REGISTER = "REGISTER";

    /** 成功 */
    public static final String RESULT_SUCCESS = "SUCCESS";
    /** 失败 */
    public static final String RESULT_FAIL = "FAIL";

    /** 小程序 */
    public static final String SOURCE_MINI = "MINI";
    /** Web 端 */
    public static final String SOURCE_WEB = "WEB";
    /** 其它 / 未识别 */
    public static final String SOURCE_UNKNOWN = "UNKNOWN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 目标账号 id；失败且无法定位账号时为 null */
    @Column(name = "user_id")
    private Long userId;

    /** 涉及的 openid（完整保存，仅用于审计，不回显前端） */
    @Column(name = "wx_openid", length = 64)
    private String wxOpenid;

    /** BIND / UNBIND / REGISTER */
    @Column(nullable = false, length = 20)
    private String action;

    /** SUCCESS / FAIL */
    @Column(nullable = false, length = 20)
    private String result;

    /** 失败原因（服务端消息），成功时为 null */
    @Column(length = 200)
    private String reason;

    /** MINI / WEB / UNKNOWN */
    @Column(length = 20)
    private String source;

    @Column(length = 64)
    private String ip;

    @Column(name = "user_agent", length = 255)
    private String userAgent;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
