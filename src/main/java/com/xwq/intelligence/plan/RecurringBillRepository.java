package com.xwq.intelligence.plan;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RecurringBillRepository extends JpaRepository<RecurringBill, Long> {

    List<RecurringBill> findByUserIdOrderByIdAsc(Long userId);

    Optional<RecurringBill> findByIdAndUserId(Long id, Long userId);

    /**
     * 自动入账专用：对当前用户的周期账单加行锁读取。
     * <p>H10: 「列账单」与「看板」两个入口可能并发触发自动入账；此前都是普通读，
     * 两个事务会看到同一个 nextDueDate 并各自补记一笔。加悲观写锁后第二个事务
     * 等待并读到已推进的 nextDueDate，从而幂等。</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM RecurringBill b WHERE b.userId = :userId ORDER BY b.id ASC")
    List<RecurringBill> findByUserIdForUpdate(@Param("userId") Long userId);
}
