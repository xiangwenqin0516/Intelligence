package com.xwq.intelligence.docwallet;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DocCardRepository extends JpaRepository<DocCard, Long> {

    List<DocCard> findByUserIdOrderByIdAsc(Long userId);

    Optional<DocCard> findByIdAndUserId(Long id, Long userId);
}
