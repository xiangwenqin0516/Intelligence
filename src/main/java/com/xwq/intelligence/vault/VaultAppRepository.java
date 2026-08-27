package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VaultAppRepository extends JpaRepository<VaultApp, Long> {

    List<VaultApp> findByUserIdOrderByNameAsc(Long userId);

    Optional<VaultApp> findByIdAndUserId(Long id, Long userId);

    boolean existsByUserIdAndName(Long userId, String name);

    long countByUserId(Long userId);
}
