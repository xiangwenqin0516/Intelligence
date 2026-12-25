package com.xwq.intelligence.reminder;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReminderPushLogRepository extends JpaRepository<ReminderPushLog, Long> {

    /** 最近推送记录（按推送时间倒序），用 Pageable 限制条数 */
    List<ReminderPushLog> findByUserIdOrderByPushedAtDescIdDesc(Long userId, Pageable pageable);
}
