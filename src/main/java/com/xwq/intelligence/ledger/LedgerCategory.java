package com.xwq.intelligence.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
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
 * 记账本类别（每个用户独立字典）。
 * <p>{@code kind} 决定该类别记支出还是收入；写流水时 type 由 kind 推导，避免误记。</p>
 * <p>{@code metaSchema} 是类别扩展字段的 JSON schema，结构由 {@link LedgerMetaSchema} 定义。</p>
 */
@Entity
@Table(
    name = "ledger_categories",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_led_cat_user_code", columnNames = {"user_id", "code"})
    },
    indexes = {
        @Index(name = "idx_led_cat_user", columnList = "user_id, kind, sort_order")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LedgerCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 类别代码，用户内唯一 */
    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 50)
    private String name;

    /** emoji 或 icon 名 */
    @Column(length = 20)
    private String icon;

    /** EXPENSE / INCOME */
    @Column(nullable = false, length = 10)
    private String kind;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    /** 系统预置不可删（仍可改名/改 icon） */
    @Column(name = "is_system", nullable = false)
    @Builder.Default
    private boolean isSystem = false;

    /** 扩展字段 schema（JSON 字符串） */
    @Column(name = "meta_schema", columnDefinition = "TEXT")
    private String metaSchema;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
