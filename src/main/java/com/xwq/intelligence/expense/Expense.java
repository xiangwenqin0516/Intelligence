package com.xwq.intelligence.expense;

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
 * 通用费用表。
 * <p>整合了原 fuel_records（油耗/充电）+ 保险 + 保养 + 停车 + 过路 + 其他。
 * 类别特有字段（如加油量/单价/加油站）存在 {@code metaJson} 中。</p>
 */
@Entity
@Table(
    name = "expenses",
    indexes = {
        @Index(name = "idx_exp_user", columnList = "user_id"),
        @Index(name = "idx_exp_vehicle_cat_date", columnList = "vehicle_id, category_code, occurred_at")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;

    /** 类别代码，引用 ExpenseCategory.code（不强制 FK，类别删除时记录保留可设为 null） */
    @Column(name = "category_code", nullable = false, length = 50)
    private String categoryCode;

    @Column(name = "occurred_at", nullable = false)
    private LocalDate occurredAt;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    /** 当时里程（油耗/保养相关时填） */
    @Column(name = "odometer_km")
    private Integer odometerKm;

    @Column(length = 200)
    private String description;

    @Column(columnDefinition = "TEXT")
    private String notes;

    /**
     * 类别特有字段（JSON 字符串）。
     * <p>如 FUEL: {@code {"volumeL":30.0,"pricePerL":7.89,"isFull":true,"station":"中石油"}}</p>
     */
    @Column(name = "meta_json", columnDefinition = "TEXT")
    private String metaJson;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
