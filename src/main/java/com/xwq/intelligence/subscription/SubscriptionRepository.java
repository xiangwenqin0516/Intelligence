package com.xwq.intelligence.subscription;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    List<Subscription> findByUserIdOrderByIdAsc(Long userId);

    Optional<Subscription> findByIdAndUserId(Long id, Long userId);
}
