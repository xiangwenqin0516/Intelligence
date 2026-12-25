package com.xwq.intelligence.reminder;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReminderSubscriptionRepository extends JpaRepository<ReminderSubscription, Long> {

    /** 最早授权的一条可用额度 */
    Optional<ReminderSubscription> findFirstByUserIdAndTemplateIdAndStatusOrderByAuthorizedAtAsc(
        Long userId, String templateId, String status);

    /** 是否还有可用额度（授权时间在有效期内） */
    boolean existsByUserIdAndStatusAndAuthorizedAtAfter(Long userId, String status, Instant after);

    /** 某模板的全部授权记录（授权时间升序） */
    List<ReminderSubscription> findByUserIdAndTemplateIdOrderByAuthorizedAtAsc(Long userId, String templateId);
}
