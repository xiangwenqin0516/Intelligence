package com.xwq.intelligence.expense;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.expense.dto.ExpenseRequest;
import com.xwq.intelligence.expense.dto.ExpenseResponse;
import com.xwq.intelligence.fuel.FuelType;
import com.xwq.intelligence.fuel.Vehicle;
import com.xwq.intelligence.fuel.VehicleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExpenseService {

    private final ExpenseRepository expenseRepository;
    private final ExpenseCategoryService categoryService;
    private final VehicleRepository vehicleRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional(readOnly = true)
    public List<ExpenseResponse> listByVehicle(Long userId, Long vehicleId, String categoryCode) {
        vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        List<Expense> expenses = (categoryCode == null || categoryCode.isBlank())
            ? expenseRepository.findByUserIdAndVehicleIdOrderByOccurredAtDescIdDesc(userId, vehicleId)
            : expenseRepository.findByUserIdAndVehicleIdAndCategoryCodeOrderByOccurredAtDescIdDesc(
                userId, vehicleId, categoryCode);
        return attachFuelConsumption(userId, vehicleId, expenses);
    }

    @Transactional
    public ExpenseResponse create(Long userId, Long vehicleId, ExpenseRequest req) {
        Vehicle v = vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        // 校验 category 存在
        categoryService.get(userId, req.categoryCode());
        String metaJson = serializeMeta(req.meta());

        Expense e = Expense.builder()
            .userId(userId)
            .vehicleId(v.getId())
            .categoryCode(req.categoryCode())
            .occurredAt(req.occurredAt())
            .amount(req.amount())
            .odometerKm(req.odometerKm())
            .description(req.description())
            .notes(req.notes())
            .metaJson(metaJson)
            .build();
        e = expenseRepository.save(e);
        return toDto(e);
    }

    @Transactional
    public ExpenseResponse update(Long userId, Long id, ExpenseRequest req) {
        Expense e = expenseRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Expense not found"));
        if (req.categoryCode() != null) {
            categoryService.get(userId, req.categoryCode());
            e.setCategoryCode(req.categoryCode());
        }
        if (req.occurredAt() != null) e.setOccurredAt(req.occurredAt());
        if (req.amount() != null) e.setAmount(req.amount());
        if (req.odometerKm() != null) e.setOdometerKm(req.odometerKm());
        if (req.description() != null) e.setDescription(req.description());
        if (req.notes() != null) e.setNotes(req.notes());
        if (req.meta() != null) e.setMetaJson(serializeMeta(req.meta()));
        e = expenseRepository.save(e);
        return toDto(e);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        Expense e = expenseRepository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Expense not found"));
        expenseRepository.delete(e);
    }

    // ========== 油耗计算 ==========

    /**
     * 为费用列表附加"百公里油耗"字段（仅 FUEL 类别）。
     * 油耗 = 本次加油量 / (本次里程 - 上次里程) × 100。
     */
    private List<ExpenseResponse> attachFuelConsumption(Long userId, Long vehicleId,
                                                         List<Expense> expenses) {
        if (expenses.isEmpty()) return List.of();

        // 拿该车所有 FUEL 记录（按时间正序），用来算 consumption
        List<Expense> allFuel = expenseRepository
            .findByUserIdAndVehicleIdAndCategoryCodeOrderByOccurredAtDescIdDesc(
                userId, vehicleId, ExpenseCategoryService.CODE_FUEL);
        // 排序：asc by occurredAt, id（按入账顺序处理同日多条）
        List<Expense> sorted = new ArrayList<>(allFuel);
        sorted.sort((a, b) -> {
            int cmp = a.getOccurredAt().compareTo(b.getOccurredAt());
            if (cmp != 0) return cmp;
            return Long.compare(a.getId(), b.getId());
        });
        Map<Long, BigDecimal> consumptionMap = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            Expense cur = sorted.get(i);
            if (i == 0 || cur.getOdometerKm() == null) {
                consumptionMap.put(cur.getId(), null);
                continue;
            }
            Expense prev = sorted.get(i - 1);
            if (prev.getOdometerKm() == null) {
                consumptionMap.put(cur.getId(), null);
                continue;
            }
            int dist = cur.getOdometerKm() - prev.getOdometerKm();
            if (dist <= 0) {
                consumptionMap.put(cur.getId(), null);
                continue;
            }
            Map<String, Object> meta = parseMeta(cur.getMetaJson());
            BigDecimal volumeL = toBigDecimal(meta.get("volumeL"));
            if (volumeL == null || volumeL.compareTo(BigDecimal.ZERO) <= 0) {
                consumptionMap.put(cur.getId(), null);
                continue;
            }
            BigDecimal consumption = volumeL.multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(dist), 2, RoundingMode.HALF_UP);
            consumptionMap.put(cur.getId(), consumption);
        }

        List<ExpenseResponse> out = new ArrayList<>(expenses.size());
        for (Expense e : expenses) {
            BigDecimal cons = consumptionMap.get(e.getId());
            out.add(toDto(e, cons));
        }
        return Collections.unmodifiableList(out);
    }

    // ========== DTO 转换 ==========

    public ExpenseResponse toDto(Expense e) {
        return toDto(e, null);
    }

    public ExpenseResponse toDto(Expense e, BigDecimal fuelConsumption) {
        Map<String, Object> meta = parseMeta(e.getMetaJson());
        return new ExpenseResponse(
            e.getId(),
            e.getVehicleId(),
            e.getCategoryCode(),
            e.getOccurredAt(),
            e.getAmount(),
            e.getOdometerKm(),
            e.getDescription(),
            e.getNotes(),
            meta,
            fuelConsumption,
            e.getCreatedAt(),
            e.getUpdatedAt()
        );
    }

    // ========== 工具 ==========

    private String serializeMeta(Map<String, Object> meta) {
        if (meta == null || meta.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(meta);
        } catch (Exception e) {
            return null;
        }
    }

    public Map<String, Object> parseMeta(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private static BigDecimal toBigDecimal(Object o) {
        if (o == null) return null;
        if (o instanceof BigDecimal bd) return bd;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(o.toString());
        } catch (Exception e) {
            return null;
        }
    }
}
