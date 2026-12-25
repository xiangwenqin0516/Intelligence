package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.expense.Expense;
import com.xwq.intelligence.expense.ExpenseRepository;
import com.xwq.intelligence.fuel.FuelRecord;
import com.xwq.intelligence.fuel.FuelRecordRepository;
import com.xwq.intelligence.fuel.Vehicle;
import com.xwq.intelligence.fuel.VehicleRepository;
import com.xwq.intelligence.plan.dto.MaintenancePlanRequest;
import com.xwq.intelligence.plan.dto.MaintenancePlanResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 车辆保养计划：按里程 / 时间（先到为准）算下次保养。
 */
@Service
@RequiredArgsConstructor
public class MaintenancePlanService {

    private static final int SOON_DAYS = 30;
    private static final int SOON_KM = 500;

    private final MaintenancePlanRepository repository;
    private final VehicleRepository vehicleRepository;
    private final FuelRecordRepository fuelRecordRepository;
    private final ExpenseRepository expenseRepository;

    @Transactional(readOnly = true)
    public List<MaintenancePlanResponse> list(Long userId) {
        List<Vehicle> vehicles = vehicleRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, Vehicle> vmap = new HashMap<>();
        Map<Long, Integer> odoCache = new HashMap<>();
        for (Vehicle v : vehicles) {
            vmap.put(v.getId(), v);
            odoCache.put(v.getId(), currentOdometer(userId, v.getId()));
        }
        return repository.findByUserIdOrderByIdAsc(userId).stream()
            .filter(p -> vmap.containsKey(p.getVehicleId()))
            .map(p -> toResponse(p, vmap.get(p.getVehicleId()), odoCache.get(p.getVehicleId())))
            .toList();
    }

    @Transactional
    public MaintenancePlanResponse create(Long userId, MaintenancePlanRequest req) {
        Vehicle v = requireVehicle(userId, req.vehicleId());
        validateIntervals(req.intervalKm(), req.intervalMonths());
        Integer odo = currentOdometer(userId, v.getId());
        MaintenancePlan p = MaintenancePlan.builder()
            .userId(userId)
            .vehicleId(v.getId())
            .name(req.name().trim())
            .intervalKm(req.intervalKm())
            .intervalMonths(req.intervalMonths())
            .lastServiceDate(req.lastServiceDate() != null ? req.lastServiceDate() : LocalDate.now())
            .lastServiceOdometer(req.lastServiceOdometer() != null ? req.lastServiceOdometer() : odo)
            .enabled(req.enabled() == null || req.enabled())
            .note(trimToNull(req.note()))
            .build();
        p = repository.save(p);
        return toResponse(p, v, odo);
    }

    @Transactional
    public MaintenancePlanResponse update(Long userId, Long id, MaintenancePlanRequest req) {
        MaintenancePlan p = require(userId, id);
        Vehicle v = requireVehicle(userId, req.vehicleId());
        validateIntervals(req.intervalKm(), req.intervalMonths());
        p.setVehicleId(v.getId());
        p.setName(req.name().trim());
        p.setIntervalKm(req.intervalKm());
        p.setIntervalMonths(req.intervalMonths());
        if (req.lastServiceDate() != null) p.setLastServiceDate(req.lastServiceDate());
        if (req.lastServiceOdometer() != null) p.setLastServiceOdometer(req.lastServiceOdometer());
        if (req.enabled() != null) p.setEnabled(req.enabled());
        p.setNote(trimToNull(req.note()));
        p = repository.save(p);
        return toResponse(p, v, currentOdometer(userId, v.getId()));
    }

    /**
     * 标记本次保养已完成：上次保养日期 = 今天，上次保养里程 = 当前里程，下次日期/里程顺延。
     */
    @Transactional
    public MaintenancePlanResponse done(Long userId, Long id) {
        MaintenancePlan p = require(userId, id);
        Vehicle v = requireVehicle(userId, p.getVehicleId());
        Integer odo = currentOdometer(userId, p.getVehicleId());
        p.setLastServiceDate(LocalDate.now());
        if (odo != null) p.setLastServiceOdometer(odo);
        p = repository.save(p);
        return toResponse(p, v, odo);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(require(userId, id));
    }

    // ==================== 内部 ====================

    @Transactional(readOnly = true)
    public MaintenancePlan require(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.MAINTENANCE_PLAN_NOT_FOUND, "保养计划不存在"));
    }

    private Vehicle requireVehicle(Long userId, Long vehicleId) {
        if (vehicleId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "车辆不能为空");
        }
        return vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
    }

    private static void validateIntervals(Integer intervalKm, Integer intervalMonths) {
        boolean kmOk = intervalKm != null && intervalKm > 0;
        boolean monthsOk = intervalMonths != null && intervalMonths > 0;
        if (!kmOk && !monthsOk) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "里程间隔与时间间隔至少填一个（大于 0）");
        }
        if (intervalKm != null && intervalKm <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "里程间隔必须大于 0");
        }
        if (intervalMonths != null && intervalMonths <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "时间间隔必须大于 0");
        }
    }

    /**
     * 该车当前里程：取加油/充电记录与车辆费用里的最高里程。
     */
    @Transactional(readOnly = true)
    public Integer currentOdometer(Long userId, Long vehicleId) {
        Integer max = null;
        // M1: 取所有加油/充电记录里的最大里程，而不是"日期最新那条"的里程
        // （补录一条旧日期的低里程记录，或最新记录没填里程时，前者会把当前里程拉小）
        List<FuelRecord> records = fuelRecordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        for (FuelRecord r : records) {
            if (r.getOdometerKm() == null) continue;
            int km = r.getOdometerKm().setScale(0, RoundingMode.HALF_UP).intValue();
            if (max == null || km > max) max = km;
        }
        for (Expense e : expenseRepository.findByUserIdAndVehicleIdOrderByOccurredAtDescIdDesc(userId, vehicleId)) {
            if (e.getOdometerKm() != null && (max == null || e.getOdometerKm() > max)) {
                max = e.getOdometerKm();
            }
        }
        return max;
    }

    public MaintenancePlanResponse toResponse(MaintenancePlan p, Vehicle v, Integer currentOdo) {
        LocalDate today = LocalDate.now();
        LocalDate nextDate = (p.getIntervalMonths() != null && p.getLastServiceDate() != null)
            ? p.getLastServiceDate().plusMonths(p.getIntervalMonths()) : null;
        Integer nextOdo = (p.getIntervalKm() != null && p.getLastServiceOdometer() != null)
            ? p.getLastServiceOdometer() + p.getIntervalKm() : null;
        Integer kmLeft = (nextOdo != null && currentOdo != null) ? nextOdo - currentOdo : null;
        Long daysLeft = nextDate != null ? ChronoUnit.DAYS.between(today, nextDate) : null;

        String status;
        boolean kmOver = kmLeft != null && kmLeft <= 0;
        boolean timeOver = daysLeft != null && daysLeft < 0;
        if ((p.isEnabled() && (kmOver || timeOver))) {
            status = "OVERDUE";
        } else if (p.isEnabled() && ((kmLeft != null && kmLeft <= SOON_KM) || (daysLeft != null && daysLeft <= SOON_DAYS))) {
            status = "SOON";
        } else {
            status = "OK";
        }
        return new MaintenancePlanResponse(
            p.getId(), p.getVehicleId(), v == null ? "" : v.getName(), p.getName(),
            p.getIntervalKm(), p.getIntervalMonths(), p.getLastServiceDate(), p.getLastServiceOdometer(),
            nextDate, nextOdo, currentOdo, kmLeft, daysLeft, status, p.isEnabled(), p.getNote()
        );
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
