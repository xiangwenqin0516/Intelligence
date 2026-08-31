package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VaultAppRepository extends JpaRepository<VaultApp, Long> {

    List<VaultApp> findByUserIdOrderByNameAsc(Long userId);

    Optional<VaultApp> findByIdAndUserId(Long id, Long userId);

    Optional<VaultApp> findByUserIdAndName(Long userId, String name);

    boolean existsByUserIdAndName(Long userId, String name);

    long countByUserId(Long userId);

    /**
     * 按 userId 聚合每个 app 的 item 数,LEFT JOIN 保证 item_count=0 的 app 也出现。
     * <p>修正前:VaultAppService.list 把全量 item 拉到内存后 groupBy,数据量大时 O(N) 内存 + 慢 SQL。</p>
     */
    @Query("SELECT a.id, COUNT(i.id) FROM VaultApp a LEFT JOIN VaultItem i " +
           "ON i.appId = a.id WHERE a.userId = :userId GROUP BY a.id")
    List<Object[]> countItemsGroupedByApp(@Param("userId") Long userId);
}
