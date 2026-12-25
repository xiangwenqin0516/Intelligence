package com.xwq.intelligence.reminder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
 * 提醒订阅授权（F2a）。
 * <p>对应表 {@code reminder_subscriptions}：
 * <pre>
 * CREATE TABLE reminder_subscriptions (
 *   id            BIGINT PRIMARY KEY AUTO_INCREMENT,
 *   user_id       BIGINT       NOT NULL,
 *   openid        VARCHAR(64) NOT NULL,
 *   template_id   VARCHAR(100) NOT NULL,
 *   authorized_at DATETIME     NOT NULL,
 *   consumed_at   DATETIME,
 *   status        VARCHAR(20)  NOT NULL DEFAULT 'AVAILABLE'
 * );
 * </pre>
 * <p>{@code status}：AVAILABLE（可用额度）/ CONSUMED（已核销）。</p>
 * <p>{@code openid} 只从服务端 {@code users.wx_openid} 取，不接受前端传入。</p>
 */
@Entity
@Table(name = "reminder_subscriptions")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReminderSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 微信 openid（服务端从 users.wx_openid 取） */
    @Column(nullable = false, length = 64)
    private String openid;

    /** 订阅消息模板 id */
    @Column(name = "template_id", nullable = false, length = 100)
    private String templateId;

    /** 授权时间 */
    @CreatedDate
    @Column(name = "authorized_at", nullable = false, updatable = false)
    private Instant authorizedAt;

    /** 核销时间 */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /** AVAILABLE / CONSUMED */
    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "AVAILABLE";
}
