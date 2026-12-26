package com.xwq.intelligence.vault;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface VaultUserKeyRepository extends JpaRepository<VaultUserKey, Long> {

    Optional<VaultUserKey> findByUserId(Long userId);

    boolean existsByUserId(Long userId);

    void deleteByUserId(Long userId);
}
