package com.xwq.intelligence.expense;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExpenseCategoryRepository extends JpaRepository<ExpenseCategory, Long> {

    /** 列出某用户的所有类别（按 sortOrder 升序） */
    List<ExpenseCategory> findByUserIdOrderBySortOrderAsc(Long userId);

    /** 某用户的特定 code（删除/更新用） */
    Optional<ExpenseCategory> findByUserIdAndCode(Long userId, String code);

    /** 某用户是否已有此 code（创建时唯一性校验） */
    boolean existsByUserIdAndCode(Long userId, String code);
}
