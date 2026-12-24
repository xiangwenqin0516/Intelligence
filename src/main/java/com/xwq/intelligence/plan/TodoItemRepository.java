package com.xwq.intelligence.plan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TodoItemRepository extends JpaRepository<TodoItem, Long> {

    List<TodoItem> findByUserIdOrderByDueDateAscIdAsc(Long userId);

    Optional<TodoItem> findByIdAndUserId(Long id, Long userId);
}
