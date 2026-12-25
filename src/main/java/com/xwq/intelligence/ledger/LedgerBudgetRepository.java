package com.xwq.intelligence.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerBudgetRepository extends JpaRepository<LedgerBudget, Long> {

    List<LedgerBudget> findByUserIdOrderByScopeAscCategoryCodeAsc(Long userId);

    /**
     * 在指定日期仍然生效的预算。
     * <p>M4: 原来的派生方法名 {@code findByUserIdAndEffectiveFromLessThanEqualAndEffectiveToIsNullOrEffectiveToGreaterThanEqual}
     * 生成的是 {@code user_id=? AND from<=? AND (to IS NULL OR to>=?)} 不带括号的 OR 查询，
     * 后半支缺少 userId 约束（跨用户泄漏）。这里改为显式 JPQL，括号写死。</p>
     */
    @Query("SELECT b FROM LedgerBudget b WHERE b.userId = :userId " +
        "AND b.effectiveFrom <= :on AND (b.effectiveTo IS NULL OR b.effectiveTo >= :on)")
    List<LedgerBudget> findEffectiveOn(@Param("userId") Long userId, @Param("on") LocalDate on);

    Optional<LedgerBudget> findByIdAndUserId(Long id, Long userId);
}
