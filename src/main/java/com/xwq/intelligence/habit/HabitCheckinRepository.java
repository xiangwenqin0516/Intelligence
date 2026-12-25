package com.xwq.intelligence.habit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface HabitCheckinRepository extends JpaRepository<HabitCheckin, Long> {

    /** 某习惯某天的那一条记录（唯一键 uk_habit_date 保证最多一条） */
    Optional<HabitCheckin> findByHabitIdAndUserIdAndCheckDate(Long habitId, Long userId, LocalDate checkDate);

    /** 某习惯在日期区间内的打卡记录（升序） */
    List<HabitCheckin> findByHabitIdAndUserIdAndCheckDateBetweenOrderByCheckDateAsc(
        Long habitId, Long userId, LocalDate from, LocalDate to);

    /** 某用户在日期区间内的全部打卡记录（升序），用于一次性算出 streak / 完成率 */
    List<HabitCheckin> findByUserIdAndCheckDateBetweenOrderByCheckDateAsc(
        Long userId, LocalDate from, LocalDate to);

    /** 删除习惯时连带清理打卡记录 */
    long deleteByHabitIdAndUserId(Long habitId, Long userId);
}
