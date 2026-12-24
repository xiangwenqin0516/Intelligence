package com.xwq.intelligence.plan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RecurringBillRepository extends JpaRepository<RecurringBill, Long> {

    List<RecurringBill> findByUserIdOrderByIdAsc(Long userId);

    Optional<RecurringBill> findByIdAndUserId(Long id, Long userId);
}
