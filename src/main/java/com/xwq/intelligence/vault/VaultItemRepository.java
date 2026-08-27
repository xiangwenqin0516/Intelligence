package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VaultItemRepository extends JpaRepository<VaultItem, Long> {

    List<VaultItem> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<VaultItem> findByUserIdAndAppIdOrderByCreatedAtDesc(Long userId, Long appId);

    List<VaultItem> findByUserIdAndUsernameContainingIgnoreCaseOrNotesContainingIgnoreCase(
        Long userId1, String keyword1, Long userId2, String keyword2);

    Optional<VaultItem> findByIdAndUserId(Long id, Long userId);

    long countByAppId(Long appId);
}
