package com.xwq.intelligence.fuel;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface FuelRecordRepository extends JpaRepository<FuelRecord, Long> {

    /** 列出某车的所有记录，按日期倒序（最新的在前） */
    List<FuelRecord> findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(Long userId, Long vehicleId);

    /** 列出某车在日期范围内的记录 */
    List<FuelRecord> findByUserIdAndVehicleIdAndRecordDateBetweenOrderByRecordDateAscOdometerKmAsc(
        Long userId, Long vehicleId, LocalDate from, LocalDate to);

    /** 单条记录，跨用户保护 */
    Optional<FuelRecord> findByIdAndUserId(Long id, Long userId);

    /** 某车辆所有记录（删车时用） */
    List<FuelRecord> findByVehicleId(Long vehicleId);

    long countByVehicleId(Long vehicleId);
}
