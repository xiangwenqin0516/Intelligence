package com.xwq.intelligence.fuel;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.fuel.dto.VehicleRequest;
import com.xwq.intelligence.fuel.dto.VehicleResponse;
import com.xwq.intelligence.plan.MaintenancePlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class VehicleService {

    private final VehicleRepository vehicleRepository;
    private final FuelRecordRepository fuelRecordRepository;
    private final MaintenancePlanRepository maintenancePlanRepository;

    @Transactional(readOnly = true)
    public List<VehicleResponse> list(Long userId) {
        List<Vehicle> vehicles = vehicleRepository.findByUserIdOrderByCreatedAtDesc(userId);
        return vehicles.stream()
            .map(v -> VehicleResponse.from(v, fuelRecordRepository.countByVehicleId(v.getId())))
            .toList();
    }

    @Transactional(readOnly = true)
    public VehicleResponse get(Long userId, Long id) {
        Vehicle v = vehicleRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        return VehicleResponse.from(v, fuelRecordRepository.countByVehicleId(v.getId()));
    }

    @Transactional
    public VehicleResponse create(Long userId, VehicleRequest req) {
        Vehicle v = Vehicle.builder()
            .userId(userId)
            .name(req.name().trim())
            .plateNumber(req.plateNumber())
            .fuelType(req.fuelType())
            .tankCapacityL(req.tankCapacityL())
            .build();
        v = vehicleRepository.save(v);
        return VehicleResponse.from(v, 0);
    }

    @Transactional
    public VehicleResponse update(Long userId, Long id, VehicleRequest req) {
        Vehicle v = vehicleRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        if (req.name() != null) v.setName(req.name().trim());
        if (req.plateNumber() != null) v.setPlateNumber(req.plateNumber());
        if (req.fuelType() != null) v.setFuelType(req.fuelType());
        if (req.tankCapacityL() != null) v.setTankCapacityL(req.tankCapacityL());
        v = vehicleRepository.save(v);
        return VehicleResponse.from(v, fuelRecordRepository.countByVehicleId(v.getId()));
    }

    /**
     * 删除车辆（级联删除所有加油记录）。
     */
    @Transactional
    public void delete(Long userId, Long id) {
        Vehicle v = vehicleRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        // 先删记录，再删车
        List<FuelRecord> records = fuelRecordRepository.findByVehicleId(v.getId());
        if (!records.isEmpty()) {
            fuelRecordRepository.deleteAll(records);
        }
        // 保养计划随车一起删，避免留下孤儿
        maintenancePlanRepository.deleteByUserIdAndVehicleId(userId, v.getId());
        vehicleRepository.delete(v);
    }
}
