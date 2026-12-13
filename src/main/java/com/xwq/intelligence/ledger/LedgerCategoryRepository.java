package com.xwq.intelligence.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerCategoryRepository extends JpaRepository<LedgerCategory, Long> {

    List<LedgerCategory> findByUserIdOrderBySortOrderAscIdAsc(Long userId);

    List<LedgerCategory> findByUserIdAndKindOrderBySortOrderAscIdAsc(Long userId, String kind);

    Optional<LedgerCategory> findByUserIdAndCode(Long userId, String code);

    boolean existsByUserIdAndCode(Long userId, String code);
}
