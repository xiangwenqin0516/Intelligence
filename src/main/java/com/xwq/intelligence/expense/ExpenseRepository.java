package com.xwq.intelligence.expense;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    /** 某车的所有费用（按日期倒序） */
    List<Expense> findByUserIdAndVehicleIdOrderByOccurredAtDescIdDesc(Long userId, Long vehicleId);

    /** 某车某类别的费用 */
    List<Expense> findByUserIdAndVehicleIdAndCategoryCodeOrderByOccurredAtDescIdDesc(
        Long userId, Long vehicleId, String categoryCode);

    /** 某车某日期范围的费用 */
    List<Expense> findByUserIdAndVehicleIdAndOccurredAtBetweenOrderByOccurredAtAscIdAsc(
        Long userId, Long vehicleId, LocalDate from, LocalDate to);

    /** 单条（跨用户保护） */
    Optional<Expense> findByIdAndUserId(Long id, Long userId);

    /** 某车某类别的所有费用（删除类别时用） */
    List<Expense> findByUserIdAndCategoryCode(Long userId, String categoryCode);
}
