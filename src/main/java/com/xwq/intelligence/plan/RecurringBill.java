package com.xwq.intelligence.plan;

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
 * 周期账单（房租 / 会员 / 还款等）。
 * <p>{@code autoCreate=true} 时：下次到期日一到，下一次打开账单/待办看板就会自动生成一条记账流水并推进到期日，
 * 不依赖定时任务（服务端没有 @Scheduled 基础设施）。</p>
 */
@Entity
@Table(
    name = "recurring_bills",
    indexes = {
        @Index(name = "idx_recur_bill_user", columnList = "user_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecurringBill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /** 记账类别代码（LedgerCategory.code） */
    @Column(name = "category_code", nullable = false, length = 50)
    private String categoryCode;

    /** 记账账户 id（LedgerAccount.id） */
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    /** CASH / WECHAT / ALIPAY / CARD / OTHER */
    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    /** MONTHLY / YEARLY */
    @Column(nullable = false, length = 10)
    @Builder.Default
    private String frequency = "MONTHLY";

    /** 每月几号（MONTHLY 时使用，1-31，超过当月天数时按当月最后一天） */
    @Column(name = "day_of_month")
    private Integer dayOfMonth;

    /** 每年几月（YEARLY 时使用，1-12） */
    @Column(name = "month_of_year")
    private Integer monthOfYear;

    /** 下次到期日 */
    @Column(name = "next_due_date", nullable = false)
    private LocalDate nextDueDate;

    /** true = 到期自动入账；false = 到期只提醒，用户手动确认 */
    @Column(name = "auto_create", nullable = false)
    @Builder.Default
    private boolean autoCreate = true;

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
