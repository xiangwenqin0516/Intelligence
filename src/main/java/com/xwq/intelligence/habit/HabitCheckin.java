package com.xwq.intelligence.habit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDate;

/**
 * 习惯打卡记录（F1）。
 * <p>对应表 {@code habit_checkins}：
 * <pre>
 * CREATE TABLE habit_checkins (
 *   id         BIGINT PRIMARY KEY AUTO_INCREMENT,
 *   habit_id   BIGINT     NOT NULL,
 *   user_id    BIGINT     NOT NULL,
 *   check_date DATE       NOT NULL,
 *   count      INT        NOT NULL DEFAULT 1,
 *   note       VARCHAR(200),
 *   created_at DATETIME   NOT NULL,
 *   UNIQUE KEY uk_habit_date (habit_id, check_date)
 * );
 * </pre>
 * <p>唯一键保证「一个习惯一天最多一条记录」，因此打卡是「读—改—写」而不是每次插入新行。</p>
 */
@Entity
@Table(
    name = "habit_checkins",
    uniqueConstraints = @UniqueConstraint(name = "uk_habit_date", columnNames = {"habit_id", "check_date"})
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HabitCheckin {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "habit_id", nullable = false)
    private Long habitId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "check_date", nullable = false)
    private LocalDate checkDate;

    /** 当天累计次数 */
    @Column(nullable = false)
    @Builder.Default
    private int count = 1;

    @Column(length = 200)
    private String note;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
