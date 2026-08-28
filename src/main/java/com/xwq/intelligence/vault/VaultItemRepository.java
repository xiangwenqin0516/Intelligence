package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VaultItemRepository extends JpaRepository<VaultItem, Long> {

    List<VaultItem> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<VaultItem> findByUserIdAndAppIdOrderByCreatedAtDesc(Long userId, Long appId);

    /**
     * 在用户范围内按关键词模糊搜索 username 或 notes。
     * <p>
     * 修正前:使用 {@code findByUserIdAndUsernameContainingIgnoreCaseOrNotesContainingIgnoreCase}
     * 会生成 {@code WHERE (user_id=? AND username LIKE ?) OR (user_id=? AND notes LIKE ?)} 的 SQL,
     * 实际等同于 {@code (user_id=A AND username LIKE) OR (user_id=A AND notes LIKE)},但极易被读错,
     * 且未来若误改参数顺序将直接产生跨用户数据泄露。改为显式 {@code @Query},强制 AND 包裹。
     * </p>
     */
    @Query("SELECT i FROM VaultItem i WHERE i.userId = :userId AND (" +
        "LOWER(i.username) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
        "LOWER(COALESCE(i.notes, '')) LIKE LOWER(CONCAT('%', :keyword, '%')))")
    List<VaultItem> searchByUserAndKeyword(@Param("userId") Long userId,
                                           @Param("keyword") String keyword);

    Optional<VaultItem> findByIdAndUserId(Long id, Long userId);

    long countByAppId(Long appId);
}
