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
import java.time.LocalDate;

/**
 * 预算（总额预算 / 分类预算；月 / 周 / 年周期）。
 * <p>{@code accountId} 为 null 表示统计所有账户合计。</p>
 */
@Entity
@Table(
    name = "ledger_budgets",
    indexes = {
        @Index(name = "idx_led_budget_user", columnList = "user_id, effective_from")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LedgerBudget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** TOTAL（总额）/ CATEGORY（分类） */
    @Column(nullable = false, length = 10)
    private String scope;

    /** scope=CATEGORY 时必填 */
    @Column(name = "category_code", length = 50)
    private String categoryCode;

    /** 可空，null = 所有账户合计 */
    @Column(name = "account_id")
    private Long accountId;

    /** MONTHLY / WEEKLY / YEARLY */
    @Column(nullable = false, length = 10)
    private String period;

    /** 预算额度 */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    /** null = 长期有效 */
    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    /** 是否结转：true = 超支额度结转到下期；false = 归零重算 */
    @Column(nullable = false)
    @Builder.Default
    private boolean rollover = false;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
