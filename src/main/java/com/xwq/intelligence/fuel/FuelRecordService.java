package com.xwq.intelligence.fuel;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.fuel.dto.FuelRecordRequest;
import com.xwq.intelligence.fuel.dto.FuelRecordResponse;
import com.xwq.intelligence.fuel.dto.ImportFuelCsvResponse;
import com.xwq.intelligence.fuel.importfeat.XiaoxiongCsvParser;
import com.xwq.intelligence.fuel.importfeat.XiaoxiongCsvParser.ParsedRow;
import com.xwq.intelligence.fuel.importfeat.XiaoxiongXlsxParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class FuelRecordService {

    private final FuelRecordRepository recordRepository;
    private final VehicleRepository vehicleRepository;

    @Transactional(readOnly = true)
    public List<FuelRecordResponse> listByVehicle(Long userId, Long vehicleId) {
        // 校验车属于自己
        vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));

        List<FuelRecord> records = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        return attachConsumption(records);
    }

    @Transactional
    public FuelRecordResponse create(Long userId, Long vehicleId, FuelRecordRequest req) {
        Vehicle v = vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));

        BigDecimal totalCost = req.totalCost() != null
            ? req.totalCost()
            : req.volumeL().multiply(req.pricePerL()).setScale(2, RoundingMode.HALF_UP);

        // 里程合理性检查：本次里程不应小于已有最大里程太多（允许手动补录）
        List<FuelRecord> existing = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        if (!existing.isEmpty()) {
            BigDecimal maxOdo = existing.get(0).getOdometerKm();
            if (req.odometerKm().compareTo(maxOdo) < 0) {
                // 倒退超过 1000km 视为录入错误
                if (maxOdo.subtract(req.odometerKm()).compareTo(new BigDecimal("1000")) > 0) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "里程数 " + req.odometerKm() + " 小于已记录的最大里程 " + maxOdo + "，疑似录错");
                }
            }
        }

        FuelRecord r = FuelRecord.builder()
            .userId(userId)
            .vehicleId(v.getId())
            .recordDate(req.recordDate())
            .odometerKm(req.odometerKm())
            .volumeL(req.volumeL())
            .pricePerL(req.pricePerL())
            .totalCost(totalCost)
            .isFull(Boolean.TRUE.equals(req.isFull()))
            .station(req.station())
            .notes(req.notes())
            .build();
        r = recordRepository.save(r);
        final Long newId = r.getId();
        // 重新计算并返回
        List<FuelRecord> all = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        List<FuelRecordResponse> responses = attachConsumption(all);
        return responses.stream()
            .filter(x -> x.id().equals(newId))
            .findFirst()
            .orElseThrow();
    }

    @Transactional
    public FuelRecordResponse update(Long userId, Long recordId, FuelRecordRequest req) {
        FuelRecord r = recordRepository.findByIdAndUserId(recordId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Fuel record not found"));

        if (req.recordDate() != null) r.setRecordDate(req.recordDate());
        if (req.odometerKm() != null) r.setOdometerKm(req.odometerKm());
        if (req.volumeL() != null) r.setVolumeL(req.volumeL());
        if (req.pricePerL() != null) r.setPricePerL(req.pricePerL());
        // 总价：优先用 req 的，否则 volumeL × pricePerL
        if (req.totalCost() != null) {
            r.setTotalCost(req.totalCost());
        } else if (req.volumeL() != null && req.pricePerL() != null) {
            r.setTotalCost(req.volumeL().multiply(req.pricePerL()).setScale(2, RoundingMode.HALF_UP));
        }
        if (req.isFull() != null) r.setFull(req.isFull());
        if (req.station() != null) r.setStation(req.station());
        if (req.notes() != null) r.setNotes(req.notes());
        r = recordRepository.save(r);
        final Long targetId = r.getId();
        final Long vehicleId = r.getVehicleId();

        List<FuelRecord> all = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        List<FuelRecordResponse> responses = attachConsumption(all);
        return responses.stream()
            .filter(x -> x.id().equals(targetId))
            .findFirst()
            .orElseThrow();
    }

    @Transactional
    public void delete(Long userId, Long recordId) {
        FuelRecord r = recordRepository.findByIdAndUserId(recordId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Fuel record not found"));
        recordRepository.delete(r);
    }

    /**
     * 给记录列表附加"百公里油耗"字段。
     * 油耗 = 本次加油量 / (本次里程 - 上次里程) × 100。
     * <p>输入：任意顺序；内部按 (recordDate ASC, odometerKm ASC) 排序后计算。</p>
     */
    private List<FuelRecordResponse> attachConsumption(List<FuelRecord> records) {
        if (records.isEmpty()) return List.of();

        // 复制并按时间正序
        List<FuelRecord> sorted = new ArrayList<>(records);
        sorted.sort((a, b) -> {
            int cmp = a.getRecordDate().compareTo(b.getRecordDate());
            if (cmp != 0) return cmp;
            return a.getOdometerKm().compareTo(b.getOdometerKm());
        });

        // 计算每条的油耗（按时间正序）
        java.util.Map<Long, BigDecimal> consumptionMap = new java.util.HashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            FuelRecord cur = sorted.get(i);
            if (i == 0) {
                consumptionMap.put(cur.getId(), null);
                continue;
            }
            FuelRecord prev = sorted.get(i - 1);
            BigDecimal distance = cur.getOdometerKm().subtract(prev.getOdometerKm());
            if (distance.compareTo(BigDecimal.ZERO) <= 0) {
                // 里程倒退/相同，油耗不可算
                consumptionMap.put(cur.getId(), null);
            } else {
                BigDecimal consumption = cur.getVolumeL()
                    .multiply(new BigDecimal("100"))
                    .divide(distance, 2, RoundingMode.HALF_UP);
                consumptionMap.put(cur.getId(), consumption);
            }
        }

        // 按原顺序（通常是倒序）返回
        List<FuelRecordResponse> result = new ArrayList<>(records.size());
        for (FuelRecord r : records) {
            result.add(FuelRecordResponse.from(r, consumptionMap.get(r.getId())));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 批量导入小熊油耗文件（CSV 或 xlsx）到指定车辆。
     * <p>根据文件后缀选 parser：.csv → CSV，.xlsx → POI。</p>
     * <p>流程：解析 → 字段映射 → 逐条插入（单条失败不影响其他）。</p>
     *
     * @return 导入结果（成功数 / 跳过数 / 跳过原因）
     */
    @Transactional
    public ImportFuelCsvResponse importFromCsv(Long userId, Long vehicleId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文件为空");
        }
        Vehicle v = vehicleRepository.findByIdAndUserId(vehicleId, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Vehicle not found"));

        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        boolean isXlsx = filename.endsWith(".xlsx");

        // 1. 解析
        List<ParsedRow> rows;
        try {
            if (isXlsx) {
                rows = new XiaoxiongXlsxParser().parse(file.getInputStream());
            } else {
                try (Reader reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8)) {
                    rows = new XiaoxiongCsvParser().parse(reader);
                }
            }
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "读取文件失败：" + e.getMessage());
        }

        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "未解析出任何记录，请确认文件格式（小熊油耗 CSV / xlsx）");
        }

        // 2. 逐条写入
        int imported = 0;
        int skipped = 0;
        List<String> skippedReasons = new ArrayList<>();
        List<ImportFuelCsvResponse.ImportedRow> importedRows = new ArrayList<>();

        for (ParsedRow row : rows) {
            try {
                FuelRecord r = FuelRecord.builder()
                    .userId(userId)
                    .vehicleId(v.getId())
                    .recordDate(row.recordDate())
                    .odometerKm(row.odometerKm())
                    .volumeL(row.volumeL())
                    .pricePerL(row.pricePerL())
                    .totalCost(row.totalCost())
                    .isFull(row.isFull())
                    .station(row.station())
                    .notes(row.notes())
                    .build();
                r = recordRepository.save(r);
                imported++;
                importedRows.add(new ImportFuelCsvResponse.ImportedRow(
                    r.getId(), r.getRecordDate().toString(), r.getOdometerKm().toPlainString()
                ));
            } catch (Exception e) {
                skipped++;
                String reason = String.format("第 %d 行（%s）：%s",
                    row.lineNumber(), row.recordDate() != null ? row.recordDate() : "?",
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                skippedReasons.add(reason);
            }
        }

        log.info("CSV 导入: userId={}, vehicleId={}, file={}, total={}, imported={}, skipped={}",
            userId, vehicleId, file.getOriginalFilename(), rows.size(), imported, skipped);

        return new ImportFuelCsvResponse(rows.size(), imported, skipped, skippedReasons, importedRows);
    }
}
