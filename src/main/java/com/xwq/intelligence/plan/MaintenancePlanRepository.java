package com.xwq.intelligence.plan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MaintenancePlanRepository extends JpaRepository<MaintenancePlan, Long> {

    List<MaintenancePlan> findByUserIdOrderByIdAsc(Long userId);

    Optional<MaintenancePlan> findByIdAndUserId(Long id, Long userId);

    List<MaintenancePlan> findByUserIdAndVehicleId(Long userId, Long vehicleId);

    void deleteByUserIdAndVehicleId(Long userId, Long vehicleId);
}
