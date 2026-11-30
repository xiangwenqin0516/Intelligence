package com.xwq.intelligence.fuel;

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
 * 加油/充电记录。
 * <p>百公里油耗 = {@code volumeL} / ({@code odometerKm} - 上次里程) × 100。</p>
 */
@Entity
@Table(
    name = "fuel_records",
    indexes = {
        @Index(name = "idx_fuel_records_user", columnList = "user_id"),
        @Index(name = "idx_fuel_records_vehicle_date", columnList = "vehicle_id, record_date")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FuelRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;

    @Column(name = "record_date", nullable = false)
    private LocalDate recordDate;

    /** 当时里程数（km） */
    @Column(name = "odometer_km", nullable = false, precision = 10, scale = 2)
    private BigDecimal odometerKm;

    /** 加油量（升）/ 充电量（kWh） */
    @Column(name = "volume_l", nullable = false, precision = 8, scale = 3)
    private BigDecimal volumeL;

    /** 单价（元/L 或 元/kWh） */
    @Column(name = "price_per_l", nullable = false, precision = 8, scale = 3)
    private BigDecimal pricePerL;

    /** 总价（元） */
    @Column(name = "total_cost", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalCost;

    /** 是否加满（影响油耗计算精度） */
    @Column(name = "is_full", nullable = false)
    private boolean isFull;

    /** 加油站（可选） */
    @Column(length = 64)
    private String station;

    @Column(length = 500)
    private String notes;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
