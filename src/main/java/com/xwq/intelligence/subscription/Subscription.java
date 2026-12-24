package com.xwq.intelligence.subscription;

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
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 订阅与会员（视频会员、云盘、软件订阅等周期性费用）。
 * <p>{@code cycle}：MONTHLY / QUARTERLY / YEARLY / ONCE；
 * {@code nextRenewAt} 可空（不设置下次续费日则不参与待办看板提醒）。</p>
 */
@Entity
@Table(
    name = "subscriptions",
    indexes = {
        @Index(name = "idx_subscriptions_user", columnList = "user_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /** MONTHLY / QUARTERLY / YEARLY / ONCE */
    @Column(nullable = false, length = 20)
    @Builder.Default
    private String cycle = "MONTHLY";

    /** 下次续费日（可空） */
    @Column(name = "next_renew_at")
    private LocalDate nextRenewAt;

    /** 是否自动续费 */
    @Column(name = "auto_renew", nullable = false)
    @Builder.Default
    private boolean autoRenew = true;

    @Column(length = 50)
    private String category;

    /** 提前提醒天数（1..90） */
    @Column(name = "remind_days", nullable = false)
    @Builder.Default
    private int remindDays = 7;

    @Column(nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(length = 200)
    private String note;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
