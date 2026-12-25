package com.xwq.intelligence.habit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HabitRepository extends JpaRepository<Habit, Long> {

    /** 全部习惯（含已归档），按排序位升序、同位按 id 升序 */
    List<Habit> findByUserIdOrderBySortOrderAscIdAsc(Long userId);

    /** 仅未归档习惯 */
    List<Habit> findByUserIdAndArchivedFalseOrderBySortOrderAscIdAsc(Long userId);

    Optional<Habit> findByIdAndUserId(Long id, Long userId);
}
