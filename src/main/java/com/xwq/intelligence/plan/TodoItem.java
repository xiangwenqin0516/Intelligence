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
 * 待办 / 到期事项（用户手动维护的一条提醒）。
 * <p>与周期账单、车辆保险、保养计划一起呈现在「待办」看板里（见 TodoBoardService）。</p>
 */
@Entity
@Table(
    name = "todo_items",
    indexes = {
        @Index(name = "idx_todo_user_due", columnList = "user_id, due_date")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TodoItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(length = 500)
    private String note;

    /** 到期日 */
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    /** DOC 证件 / VEHICLE 车辆 / BILL 账单 / SUBSCRIPTION 订阅 / OTHER 其他 */
    @Column(nullable = false, length = 20)
    @Builder.Default
    private String category = "OTHER";

    /** NONE 一次性 / MONTHLY 每月 / YEARLY 每年 */
    @Column(name = "repeat_type", nullable = false, length = 10)
    @Builder.Default
    private String repeatType = "NONE";

    /** 提前多少天进入「即将到期」 */
    @Column(name = "remind_days", nullable = false)
    @Builder.Default
    private Integer remindDays = 7;

    @Column(nullable = false)
    @Builder.Default
    private boolean done = false;

    @Column(name = "done_at")
    private Instant doneAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
