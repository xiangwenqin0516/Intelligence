package com.xwq.intelligence.fuel;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.fuel.dto.FuelStatsResponse;
import com.xwq.intelligence.fuel.dto.FuelStatsResponse.MonthlyPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class FuelStatsService {

    private final VehicleRepository vehicleRepository;
    private final FuelRecordRepository recordRepository;

    /**
     * 统计某车在日期范围内的油耗数据。
     *
     * @param from 起始日期（包含），为空则取所有记录最早的一天
     * @param to   结束日期（包含），为空则取所有记录最晚的一天
     */
    @Transactional(readOnly = true)
    public FuelStatsResponse stats(Long userId, Long vehicleId, LocalDate from, LocalDate to) {
        vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));

        List<FuelRecord> records = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        if (records.isEmpty()) {
            return new FuelStatsResponse(
                from != null ? from.toString() : null,
                to != null ? to.toString() : null,
                0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, null, null, null, List.of()
            );
        }

        // 默认日期范围 = 所有记录的时间跨度
        if (from == null) from = records.stream().map(FuelRecord::getRecordDate).min(Comparator.naturalOrder()).orElseThrow();
        if (to == null) to = records.stream().map(FuelRecord::getRecordDate).max(Comparator.naturalOrder()).orElseThrow();

        // 过滤日期范围 + 按时间正序
        List<FuelRecord> inRange = new ArrayList<>();
        for (FuelRecord r : records) {
            if (!r.getRecordDate().isBefore(from) && !r.getRecordDate().isAfter(to)) {
                inRange.add(r);
            }
        }
        inRange.sort(Comparator.comparing(FuelRecord::getRecordDate)
            .thenComparing(FuelRecord::getOdometerKm));

        // 总数
        int n = inRange.size();
        BigDecimal totalSpent = inRange.stream().map(FuelRecord::getTotalCost)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalVolume = inRange.stream().map(FuelRecord::getVolumeL)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 总行驶距离 = 范围内最后里程 - 最先里程（首尾里程跨度）
        BigDecimal totalDistance = BigDecimal.ZERO;
        if (n >= 2) {
            totalDistance = inRange.get(n - 1).getOdometerKm()
                .subtract(inRange.get(0).getOdometerKm());
            if (totalDistance.compareTo(BigDecimal.ZERO) < 0) totalDistance = BigDecimal.ZERO;
        }

        BigDecimal avgPrice = totalVolume.compareTo(BigDecimal.ZERO) > 0
            ? totalSpent.divide(totalVolume, 3, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        // 平均油耗 = 总加油量 / 总距离 × 100
        BigDecimal avgConsumption = null;
        if (totalDistance.compareTo(BigDecimal.ZERO) > 0 && totalVolume.compareTo(BigDecimal.ZERO) > 0) {
            avgConsumption = totalVolume.multiply(new BigDecimal("100"))
                .divide(totalDistance, 2, RoundingMode.HALF_UP);
        }

        // 最佳/最差：遍历相邻对算每条油耗
        BigDecimal best = null, worst = null;
        for (int i = 1; i < inRange.size(); i++) {
            BigDecimal d = inRange.get(i).getOdometerKm().subtract(inRange.get(i - 1).getOdometerKm());
            if (d.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal c = inRange.get(i).getVolumeL()
                .multiply(new BigDecimal("100"))
                .divide(d, 2, RoundingMode.HALF_UP);
            if (best == null || c.compareTo(best) < 0) best = c;
            if (worst == null || c.compareTo(worst) > 0) worst = c;
        }

        // 月度趋势
        List<MonthlyPoint> trend = monthlyTrend(inRange);

        return new FuelStatsResponse(
            from.toString(), to.toString(),
            n, totalSpent, totalVolume, totalDistance,
            avgPrice, avgConsumption, best, worst, trend
        );
    }

    /**
     * 按月聚合：每月总花费 / 总油量 / 总距离 / 油耗。
     */
    private List<MonthlyPoint> monthlyTrend(List<FuelRecord> sorted) {
        // month -> list of records
        Map<YearMonth, List<FuelRecord>> grouped = new TreeMap<>();
        for (FuelRecord r : sorted) {
            YearMonth ym = YearMonth.from(r.getRecordDate());
            grouped.computeIfAbsent(ym, k -> new ArrayList<>()).add(r);
        }
        List<MonthlyPoint> out = new ArrayList<>();
        for (Map.Entry<YearMonth, List<FuelRecord>> e : grouped.entrySet()) {
            List<FuelRecord> rs = e.getValue();
            BigDecimal spent = rs.stream().map(FuelRecord::getTotalCost).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal volume = rs.stream().map(FuelRecord::getVolumeL).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal dist = BigDecimal.ZERO;
            if (rs.size() >= 2) {
                dist = rs.get(rs.size() - 1).getOdometerKm().subtract(rs.get(0).getOdometerKm());
                if (dist.compareTo(BigDecimal.ZERO) < 0) dist = BigDecimal.ZERO;
            }
            BigDecimal cons = (dist.compareTo(BigDecimal.ZERO) > 0 && volume.compareTo(BigDecimal.ZERO) > 0)
                ? volume.multiply(new BigDecimal("100")).divide(dist, 2, RoundingMode.HALF_UP)
                : null;
            out.add(new MonthlyPoint(
                e.getKey().toString(),  // yyyy-MM
                spent, volume, dist, cons
            ));
        }
        return out;
    }
}
