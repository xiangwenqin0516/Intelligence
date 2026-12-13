package com.xwq.intelligence.ledger;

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

/**
 * 记账本账户（现金 / 微信 / 支付宝 / 银行卡 / 信用卡…）。
 * <p><b>余额不落库</b>：{@code balance = initialBalance + Σ(流水变动)}，由 LedgerStatsService 实时聚合。
 * 存余额字段虽然查询快，但会产生并发/编辑/删除导致的对不上风险；个人场景数据量小，聚合无压力。</p>
 */
@Entity
@Table(
    name = "ledger_accounts",
    indexes = {
        @Index(name = "idx_led_acct_user", columnList = "user_id, sort_order")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LedgerAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 账户名称，如「微信」「招行储蓄卡」 */
    @Column(nullable = false, length = 50)
    private String name;

    /** CASH / WECHAT / ALIPAY / BANK_CARD / CREDIT_CARD / OTHER */
    @Column(nullable = false, length = 20)
    private String type;

    @Column(nullable = false, length = 8)
    @Builder.Default
    private String currency = "CNY";

    @Column(length = 20)
    private String icon;

    /** 期初余额（手动设定，如信用卡已有欠款、账本启用时已有存款） */
    @Column(name = "initial_balance", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal initialBalance = BigDecimal.ZERO;

    /** 信用额度，仅 CREDIT_CARD */
    @Column(name = "credit_limit", precision = 12, scale = 2)
    private BigDecimal creditLimit;

    /** 归档后不参与统计，但保留历史流水 */
    @Column(name = "is_archived", nullable = false)
    @Builder.Default
    private boolean isArchived = false;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
