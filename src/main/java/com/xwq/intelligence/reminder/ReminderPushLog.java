package com.xwq.intelligence.reminder;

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
 * 提醒推送记录（F2a）。
 * <p>对应表 {@code reminder_push_log}：
 * <pre>
 * CREATE TABLE reminder_push_log (
 *   id          BIGINT PRIMARY KEY AUTO_INCREMENT,
 *   user_id     BIGINT       NOT NULL,
 *   template_id VARCHAR(100) NOT NULL,
 *   source_type VARCHAR(30)  NOT NULL,
 *   source_id   BIGINT       NOT NULL,
 *   remind_at   DATE         NOT NULL,
 *   payload     VARCHAR(500),
 *   pushed_at   DATETIME     NOT NULL,
 *   UNIQUE KEY uk_push (user_id, template_id, source_type, source_id, remind_at)
 * );
 * </pre>
 * <p>本次迭代只建表 + 提供查询接口，实际写入由下一迭代的推送任务负责。</p>
 */
@Entity
@Table(
    name = "reminder_push_log",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_push",
        columnNames = {"user_id", "template_id", "source_type", "source_id", "remind_at"}
    )
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReminderPushLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 订阅消息模板 id */
    @Column(name = "template_id", nullable = false, length = 100)
    private String templateId;

    /** 来源类型（TODO / BILL / SUBSCRIPTION ...） */
    @Column(name = "source_type", nullable = false, length = 30)
    private String sourceType;

    /** 来源实体 id */
    @Column(name = "source_id", nullable = false)
    private Long sourceId;

    /** 提醒日期 */
    @Column(name = "remind_at", nullable = false)
    private LocalDate remindAt;

    /** 推送内容（JSON 摘要） */
    @Column(length = 500)
    private String payload;

    @CreatedDate
    @Column(name = "pushed_at", nullable = false, updatable = false)
    private Instant pushedAt;
}
