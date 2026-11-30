package com.xwq.intelligence.expense;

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
 * 费用类别字典。
 * <p>每个用户独立的字典。系统预置 6 个（FUEL/INSURANCE/MAINTENANCE/PARKING/TOLL/OTHER），
 * 用户可自由添加自定义类别，并定义该类别的"扩展字段"。</p>
 *
 * <p>{@code metaSchema} 用 JSON 描述扩展字段，形如：</p>
 * <pre>
 * {
 *   "fields": [
 *     {"key":"volumeL","label":"加油量 (L)","type":"number","required":true},
 *     {"key":"isFull","label":"是否加满","type":"boolean"},
 *     {"key":"station","label":"加油站","type":"string"}
 *   ]
 * }
 * </pre>
 */
@Entity
@Table(
    name = "expense_categories",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_exp_cat_user_code", columnNames = {"user_id", "code"})
    },
    indexes = {
        @Index(name = "idx_exp_cat_user", columnList = "user_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExpenseCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 类别代码，用户内唯一。自定义类别也用此字段。 */
    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 50)
    private String name;

    /** emoji 或 icon 名 */
    @Column(length = 20)
    private String icon;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    /** 系统预置不可删（仍可改名/改 icon） */
    @Column(name = "is_system", nullable = false)
    private boolean isSystem;

    /**
     * 扩展字段 schema（JSON 字符串）。
     * <p>系统预置类别在 seeder 中设置；用户自定义类别在创建时由前端提交。</p>
     */
    @Column(name = "meta_schema", columnDefinition = "TEXT")
    private String metaSchema;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
