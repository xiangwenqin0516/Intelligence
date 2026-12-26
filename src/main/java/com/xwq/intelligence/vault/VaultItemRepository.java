package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VaultItemRepository extends JpaRepository<VaultItem, Long> {

    List<VaultItem> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<VaultItem> findByUserIdAndAppIdOrderByCreatedAtDesc(Long userId, Long appId);

    /**
     * <b>刻意没有「按关键词搜索」的查询方法。</b>
     * <p>改造前这里有 {@code searchByUserAndKeyword}（H13 修复：显式 {@code @Query} 强制 AND 包裹，
     * 避免生成 {@code (user_id=A AND username LIKE) OR (user_id=B AND notes LIKE)} 这类
     * 可能跨用户泄露的 SQL）。</p>
     * <p>引入「用户自定义密钥 + 用户名可加密」后，用户名可能以密文存储，
     * SQL {@code LIKE} 对密文没有意义，搜索改为在 {@code VaultItemService} 里
     * 先按 {@code user_id} 取条目、再解出用户名在内存里匹配。</p>
     * <p>安全保证等价甚至更强：候选集始终来自 {@code findByUserId*},
     * 跨用户的数据不可能进入结果集。</p>
     */
    Optional<VaultItem> findByIdAndUserId(Long id, Long userId);

    long countByAppId(Long appId);
}
