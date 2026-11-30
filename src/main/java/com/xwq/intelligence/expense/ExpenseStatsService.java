package com.xwq.intelligence.expense;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.expense.dto.ExpenseStatsResponse;
import com.xwq.intelligence.expense.dto.ExpenseStatsResponse.ByCategory;
import com.xwq.intelligence.expense.dto.ExpenseStatsResponse.MonthlyPoint;
import com.xwq.intelligence.fuel.Vehicle;
import com.xwq.intelligence.fuel.VehicleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class ExpenseStatsService {

    private final ExpenseRepository expenseRepository;
    private final VehicleRepository vehicleRepository;

    /**
     * 跨类别统计 + 月度趋势。
     * <p>注意：油耗字段（百公里油耗/平均油耗/总里程）只在 FUEL 类别计算。</p>
     */
    @Transactional(readOnly = true)
    public ExpenseStatsResponse stats(Long userId, Long vehicleId, LocalDate from, LocalDate to) {
        Vehicle v = vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));
        // 没传日期 → 默认全量
        List<Expense> all = expenseRepository
            .findByUserIdAndVehicleIdOrderByOccurredAtDescIdDesc(userId, vehicleId);
        if (all.isEmpty()) {
            return ExpenseStatsResponse.empty();
        }
        if (from == null) from = all.stream().map(Expense::getOccurredAt).min(Comparator.naturalOrder()).orElseThrow();
        if (to == null) to = all.stream().map(Expense::getOccurredAt).max(Comparator.naturalOrder()).orElseThrow();

        // 过滤 + 排序 asc
        List<Expense> inRange = new ArrayList<>();
        for (Expense e : all) {
            if (!e.getOccurredAt().isBefore(from) && !e.getOccurredAt().isAfter(to)) {
                inRange.add(e);
            }
        }
        inRange.sort(Comparator.comparing(Expense::getOccurredAt)
            .thenComparing(Expense::getId));

        // 按类别聚合
        Map<String, ByCategory> byCategoryMap = new TreeMap<>();
        for (Expense e : inRange) {
            ByCategory stat = byCategoryMap.computeIfAbsent(e.getCategoryCode(),
                k -> new ByCategory(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0));
            byCategoryMap.put(e.getCategoryCode(), new ByCategory(
                stat.count() + 1,
                stat.spent().add(e.getAmount()),
                stat.amount(),
                stat.distanceKm(),
                stat.recordCount() + 1
            ));
        }

        // 油耗特殊：计算总里程和总油量
        BigDecimal totalVolumeL = BigDecimal.ZERO;
        BigDecimal totalDistanceKm = BigDecimal.ZERO;
        BigDecimal totalSpentFuel = BigDecimal.ZERO;
        int fuelRecordCount = 0;
        List<Expense> fuelAsc = new ArrayList<>();
        for (Expense e : inRange) {
            if (ExpenseCategoryService.CODE_FUEL.equals(e.getCategoryCode())) {
                fuelAsc.add(e);
                fuelRecordCount++;
                totalSpentFuel = totalSpentFuel.add(e.getAmount());
            }
        }
        if (fuelAsc.size() >= 2 && fuelAsc.get(fuelAsc.size() - 1).getOdometerKm() != null
            && fuelAsc.get(0).getOdometerKm() != null) {
            int dist = fuelAsc.get(fuelAsc.size() - 1).getOdometerKm() - fuelAsc.get(0).getOdometerKm();
            if (dist > 0) totalDistanceKm = BigDecimal.valueOf(dist);
        }
        // 总油量从 metaJson 读
        com.fasterxml.jackson.databind.ObjectMapper fuelMapper = new com.fasterxml.jackson.databind.ObjectMapper();
        for (Expense e : fuelAsc) {
            try {
                Map<String, Object> meta = fuelMapper.readValue(
                    e.getMetaJson() == null ? "{}" : e.getMetaJson(),
                    new com.fasterxml.jackson.core.type.TypeReference<>() {});
                Object vol = meta.get("volumeL");
                if (vol != null) {
                    totalVolumeL = totalVolumeL.add(vol instanceof Number n
                        ? BigDecimal.valueOf(n.doubleValue())
                        : new BigDecimal(vol.toString()));
                }
            } catch (Exception ignore) {}
        }
        // 替换 FUEL 统计
        byCategoryMap.put(ExpenseCategoryService.CODE_FUEL, new ByCategory(
            fuelRecordCount, totalSpentFuel, totalVolumeL, totalDistanceKm, fuelRecordCount));

        // 月度趋势
        List<MonthlyPoint> trend = monthlyTrend(inRange);

        // 合计
        int totalCount = inRange.size();
        BigDecimal totalSpent = inRange.stream().map(Expense::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgConsumption = null;
        if (totalDistanceKm.compareTo(BigDecimal.ZERO) > 0 && totalVolumeL.compareTo(BigDecimal.ZERO) > 0) {
            avgConsumption = totalVolumeL.multiply(BigDecimal.valueOf(100))
                .divide(totalDistanceKm, 2, RoundingMode.HALF_UP);
        }

        return new ExpenseStatsResponse(
            from.toString(), to.toString(),
            totalCount, totalSpent, totalVolumeL, totalDistanceKm, avgConsumption,
            byCategoryMap, trend
        );
    }

    private List<MonthlyPoint> monthlyTrend(List<Expense> sorted) {
        Map<YearMonth, List<Expense>> grouped = new TreeMap<>();
        for (Expense e : sorted) {
            YearMonth ym = YearMonth.from(e.getOccurredAt());
            grouped.computeIfAbsent(ym, k -> new ArrayList<>()).add(e);
        }
        List<MonthlyPoint> out = new ArrayList<>();
        for (Map.Entry<YearMonth, List<Expense>> entry : grouped.entrySet()) {
            List<Expense> rs = entry.getValue();
            Map<String, BigDecimal> spent = new HashMap<>();
            BigDecimal totalForMonth = BigDecimal.ZERO;
            for (Expense e : rs) {
                spent.merge(e.getCategoryCode(), e.getAmount(), BigDecimal::add);
                totalForMonth = totalForMonth.add(e.getAmount());
            }
            out.add(new MonthlyPoint(entry.getKey().toString(), totalForMonth, spent));
        }
        return out;
    }
}
