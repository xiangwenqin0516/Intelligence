package com.xwq.intelligence.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerBudgetRepository extends JpaRepository<LedgerBudget, Long> {

    List<LedgerBudget> findByUserIdOrderByScopeAscCategoryCodeAsc(Long userId);

    /** 在指定日期仍然生效的预算 */
    List<LedgerBudget> findByUserIdAndEffectiveFromLessThanEqualAndEffectiveToIsNullOrEffectiveToGreaterThanEqual(
        Long userId, LocalDate on, LocalDate on2);

    Optional<LedgerBudget> findByIdAndUserId(Long id, Long userId);
}
