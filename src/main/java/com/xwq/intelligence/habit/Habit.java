package com.xwq.intelligence.habit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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

/**
 * 习惯（F1 打卡）。
 * <p>对应表 {@code habits}：
 * <pre>
 * CREATE TABLE habits (
 *   id           BIGINT PRIMARY KEY AUTO_INCREMENT,
 *   user_id      BIGINT      NOT NULL,
 *   name         VARCHAR(50) NOT NULL,
 *   icon         VARCHAR(20) NOT NULL DEFAULT '✅',
 *   color        VARCHAR(20),
 *   target_count INT         NOT NULL DEFAULT 1,
 *   sort_order   INT         NOT NULL DEFAULT 0,
 *   archived     TINYINT     NOT NULL DEFAULT 0,
 *   created_at   DATETIME    NOT NULL,
 *   updated_at   DATETIME    NOT NULL
 * );
 * </pre>
 * <p>{@code targetCount} 表示每天要完成几次（默认 1 次）；{@code archived} 为归档标记，
 * 归档后不再出现在首页打卡卡片与汇总里，但历史打卡记录保留。</p>
 */
@Entity
@Table(name = "habits")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Habit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String icon = "✅";

    @Column(length = 20)
    private String color;

    /** 每日目标次数（1..999） */
    @Column(name = "target_count", nullable = false)
    @Builder.Default
    private int targetCount = 1;

    /** 排序位（小的在前） */
    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 0;

    /** 是否归档 */
    @Column(nullable = false)
    @Builder.Default
    private boolean archived = false;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
