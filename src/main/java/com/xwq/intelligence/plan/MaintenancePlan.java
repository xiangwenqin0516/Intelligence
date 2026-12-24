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

import java.time.Instant;
import java.time.LocalDate;

/**
 * 车辆保养计划（如「机油 1 万公里 / 12 个月」）。
 * <p>下次保养由 {@code lastService* + interval*} 推算，里程取该车当前最高里程。</p>
 */
@Entity
@Table(
    name = "maintenance_plans",
    indexes = {
        @Index(name = "idx_maint_plan_user", columnList = "user_id"),
        @Index(name = "idx_maint_plan_vehicle", columnList = "user_id, vehicle_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MaintenancePlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;

    /** 保养项目名，如「机油」「空气滤芯」 */
    @Column(nullable = false, length = 100)
    private String name;

    /** 里程间隔（km），可空 */
    @Column(name = "interval_km")
    private Integer intervalKm;

    /** 时间间隔（月），可空 */
    @Column(name = "interval_months")
    private Integer intervalMonths;

    /** 上次保养日期 */
    @Column(name = "last_service_date")
    private LocalDate lastServiceDate;

    /** 上次保养时里程（km） */
    @Column(name = "last_service_odometer")
    private Integer lastServiceOdometer;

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
