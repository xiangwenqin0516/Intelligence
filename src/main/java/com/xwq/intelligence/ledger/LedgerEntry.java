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
 * 记账本流水（支出 / 收入 / 账户间转账）。
 * <p>金额统一存正数，方向由 {@code type} 决定。</p>
 * <p>转账用<b>单条</b>记录 + 对端账户字段（{@code transferAccountId}），而不是生成两条流水：
 * 两条的话用户改金额只改一半就永远对不上；单条在统计时整体排除，不污染收支总额。</p>
 */
@Entity
@Table(
    name = "ledger_entries",
    indexes = {
        @Index(name = "idx_led_entry_user_date", columnList = "user_id, occurred_at"),
        @Index(name = "idx_led_entry_user_cat_date", columnList = "user_id, category_code, occurred_at"),
        @Index(name = "idx_led_entry_account", columnList = "user_id, account_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 账户（付款 / 收款 / 转出方） */
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    /** TRANSFER 时的转入账户；其余 type 必须为 null */
    @Column(name = "transfer_account_id")
    private Long transferAccountId;

    /** 类别代码，引用 LedgerCategory.code（不强制 FK，类别删除时记录保留） */
    @Column(name = "category_code", nullable = false, length = 50)
    private String categoryCode;

    /** EXPENSE / INCOME / TRANSFER */
    @Column(nullable = false, length = 10)
    private String type;

    @Column(name = "occurred_at", nullable = false)
    private LocalDate occurredAt;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /** 摘要 */
    @Column(length = 200)
    private String description;

    @Column(columnDefinition = "TEXT")
    private String notes;

    /** CASH / WECHAT / ALIPAY / CARD / OTHER */
    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    /** 商户 / 对象 */
    @Column(length = 100)
    private String merchant;

    /** 类别扩展字段（JSON 字符串） */
    @Column(name = "meta_json", columnDefinition = "TEXT")
    private String metaJson;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
