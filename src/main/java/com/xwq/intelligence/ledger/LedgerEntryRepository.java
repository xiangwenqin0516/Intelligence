package com.xwq.intelligence.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** 用户全部流水（按日期倒序） */
    List<LedgerEntry> findByUserIdOrderByOccurredAtDescIdDesc(Long userId);

    List<LedgerEntry> findByUserIdAndAccountIdOrderByOccurredAtDescIdDesc(Long userId, Long accountId);

    List<LedgerEntry> findByUserIdAndCategoryCodeOrderByOccurredAtDescIdDesc(Long userId, String categoryCode);

    /** 日期区间内的流水（按日期正序，便于按月聚合） */
    List<LedgerEntry> findByUserIdAndOccurredAtBetweenOrderByOccurredAtAscIdAsc(
        Long userId, LocalDate from, LocalDate to);

    /** 单条（跨用户保护） */
    Optional<LedgerEntry> findByIdAndUserId(Long id, Long userId);

    /** 某类别下的流水（删除类别时用） */
    List<LedgerEntry> findByUserIdAndCategoryCode(Long userId, String categoryCode);

    /** 某账户下的流水（删除账户时用） */
    List<LedgerEntry> findByUserIdAndAccountId(Long userId, Long accountId);

    /** 某账户作为转账对端的流水（删除账户时用） */
    List<LedgerEntry> findByUserIdAndTransferAccountId(Long userId, Long accountId);
}
