package com.xwq.intelligence.fuel;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.expense.Expense;
import com.xwq.intelligence.expense.ExpenseCategoryService;
import com.xwq.intelligence.expense.ExpenseRepository;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class FuelRecordService {

    private final FuelRecordRepository recordRepository;
    private final VehicleRepository vehicleRepository;
    /** M1: 导入逐行落库必须走独立事务，见 {@link FuelImportRowWriter} */
    private final FuelImportRowWriter importRowWriter;
    /** 车辆详情页 / 费用统计读的是 expenses 表，导入时要把每条加油记录同步成一条「加油」费用记录 */
    private final ExpenseRepository expenseRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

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

        // L3: 里程合理性检查（本次里程不应比该车已有最大里程倒退超过 1000km）
        validateOdometer(userId, vehicleId, req.odometerKm(), null);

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

        // L3: update 之前完全不做里程校验，可绕过 create 的 1000km 防错；这里补上
        // （比对时排除自身，否则「把最大里程那条改小」会被自己卡住）
        validateOdometer(userId, r.getVehicleId(), req.odometerKm(), r.getId());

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
     * 里程合理性校验（L3）。
     *
     * <p>修正前注释写的是「已有最大里程」，代码却取 {@code findBy...OrderByRecordDateDesc} 的
     * 第 0 条 —— 那是<b>最新日期</b>记录的里程，不是最大值：补录一条旧记录后基准就错了。
     * 这里改成真正遍历求最大值。</p>
     *
     * @param excludeRecordId 编辑时排除记录自身（null 表示新建）
     */
    private void validateOdometer(Long userId, Long vehicleId, BigDecimal odometerKm, Long excludeRecordId) {
        if (odometerKm == null) {
            return;
        }
        List<FuelRecord> existing = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        BigDecimal maxOdo = null;
        for (FuelRecord r : existing) {
            if (excludeRecordId != null && excludeRecordId.equals(r.getId())) {
                continue;
            }
            BigDecimal odo = r.getOdometerKm();
            if (odo == null) {
                continue;
            }
            if (maxOdo == null || odo.compareTo(maxOdo) > 0) {
                maxOdo = odo;
            }
        }
        if (maxOdo == null) {
            return;
        }
        // 倒退超过 1000km 视为录入错误（允许小幅回填）
        if (odometerKm.compareTo(maxOdo) < 0
            && maxOdo.subtract(odometerKm).compareTo(new BigDecimal("1000")) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                "里程数 " + odometerKm + " 小于已记录的最大里程 " + maxOdo + "，疑似录错");
        }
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
     * <p>流程：解析 → 查重 → 字段映射 → 逐条插入（单条失败不影响其他）。</p>
     * <p>查重规则：与已有记录（或同一文件里已导入的行）相比，
     * 同日期且里程数值相等，或同日期且油量与总价数值都相等，视为重复行直接跳过；
     * 重复行单独计入 {@code duplicates}，不计入 {@code imported} 也不计入 {@code skipped}。</p>
     * <p>同步：每一行的加油记录（新导入的用这条、重复行用库里那条）都会确保在
     * {@code expenses} 表有一条对应的「加油」费用记录——车辆详情页与费用统计读的是那张表。
     * 重复行若缺费用记录也会补齐，因此把同一个文件再导入一次即可修复历史缺失。</p>
     *
     * @return 导入结果（成功数 / 重复数 / 跳过数 / 跳过原因）
     */
    // M1: 不加 @Transactional —— 每行由 importRowWriter 独立事务提交，
    // 否则某行失败会把外层事务标记成 rollback-only，提交时整批回滚 + 500。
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

        // 2. 查重索引：已有记录的「日期+里程」与「日期+油量+总价」；同文件内已导入的行也加入索引
        Set<String> seenOdometerKeys = new HashSet<>();
        Set<String> seenAmountKeys = new HashSet<>();
        List<FuelRecord> existing = recordRepository
            .findByUserIdAndVehicleIdOrderByRecordDateDescOdometerKmDesc(userId, vehicleId);
        // 重复行也要能把缺失的费用记录补齐，所以按查重键留一份记录引用（字段以库里这条为准）
        Map<String, FuelRecord> existingByKey = new HashMap<>();
        for (FuelRecord r : existing) {
            rememberKeys(seenOdometerKeys, seenAmountKeys,
                r.getRecordDate(), r.getOdometerKm(), r.getVolumeL(), r.getTotalCost());
            rememberRecord(existingByKey, r);
        }

        // 2.1 expenses（车辆详情 / 费用统计实际读的表）里已有「加油」费用记录的查重键
        Set<String> expenseOdometerKeys = new HashSet<>();
        Set<String> expenseAmountKeys = new HashSet<>();
        List<Expense> existingExpenses = expenseRepository
            .findByUserIdAndVehicleIdOrderByOccurredAtDescIdDesc(userId, vehicleId);
        for (Expense e : existingExpenses) {
            if (!ExpenseCategoryService.CODE_FUEL.equals(e.getCategoryCode())) continue;
            String eo = odometerKey(e.getOccurredAt(),
                e.getOdometerKm() == null ? null : BigDecimal.valueOf(e.getOdometerKm()));
            if (eo != null) expenseOdometerKeys.add(eo);
            String ea = expenseAmountKey(e.getOccurredAt(), e.getAmount());
            if (ea != null) expenseAmountKeys.add(ea);
        }

        // 3. 逐条写入
        int imported = 0;
        int duplicates = 0;
        int skipped = 0;
        int expenseSynced = 0;
        List<String> skippedReasons = new ArrayList<>();
        List<ImportFuelCsvResponse.ImportedRow> importedRows = new ArrayList<>();

        for (ParsedRow row : rows) {
            String odoKey = odometerKey(row.recordDate(), row.odometerKm());
            String amountKey = amountKey(row.recordDate(), row.volumeL(), row.totalCost());
            boolean duplicate = (odoKey != null && seenOdometerKeys.contains(odoKey))
                || (amountKey != null && seenAmountKeys.contains(amountKey));
            // 这一行对应的加油记录（失败跳过时为 null，不同步费用记录）
            FuelRecord target;
            if (duplicate) {
                duplicates++;
                target = existingByKey.get(odoKey);
                if (target == null) target = existingByKey.get(amountKey);
            } else {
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
                    // M1: 每行独立事务（REQUIRES_NEW + saveAndFlush），失败只跳过这一行
                    r = importRowWriter.save(r);
                    // 只在落库成功后记入索引，避免失败行把后面的同内容行误判成重复
                    rememberKeys(seenOdometerKeys, seenAmountKeys,
                        r.getRecordDate(), r.getOdometerKm(), r.getVolumeL(), r.getTotalCost());
                    rememberRecord(existingByKey, r);
                    imported++;
                    importedRows.add(new ImportFuelCsvResponse.ImportedRow(
                        r.getId(), r.getRecordDate().toString(), r.getOdometerKm().toPlainString()
                    ));
                    target = r;
                } catch (Exception e) {
                    skipped++;
                    String reason = String.format("第 %d 行（%s）：%s",
                        row.lineNumber(), row.recordDate() != null ? row.recordDate() : "?",
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                    skippedReasons.add(reason);
                    target = null;
                }
            }

            // 3.1 同步一条「加油」费用记录；缺就补、已有就跳过（重复导入也能把漏掉的补齐）
            if (target != null && mirrorFuelExpense(userId, v.getId(), target,
                expenseOdometerKeys, expenseAmountKeys)) {
                expenseSynced++;
            }
        }

        log.info("CSV 导入: userId={}, vehicleId={}, file={}, total={}, imported={}, duplicates={}, skipped={}, expenseSynced={}",
            userId, vehicleId, file.getOriginalFilename(), rows.size(), imported, duplicates, skipped, expenseSynced);

        return new ImportFuelCsvResponse(rows.size(), imported, duplicates, skipped,
            expenseSynced, skippedReasons, importedRows);
    }

    /** 把一条加油记录按查重键登记进索引，便于重复行找回库里那条记录 */
    private static void rememberRecord(Map<String, FuelRecord> byKey, FuelRecord r) {
        String odoKey = odometerKey(r.getRecordDate(), r.getOdometerKm());
        if (odoKey != null) byKey.put(odoKey, r);
        String amountKey = amountKey(r.getRecordDate(), r.getVolumeL(), r.getTotalCost());
        if (amountKey != null) byKey.put(amountKey, r);
    }

    /**
     * 把加油记录同步成 expenses 表的一条「加油」费用记录（车辆详情、费用统计读的是这张表）。
     * <p>字段口径与历史回填一致：amount = 总价、odometerKm = 里程，
     * metaJson 里带 volumeL / pricePerL / isFull / station（百公里油耗靠它计算）。</p>
     *
     * @return 实际写入了一条新费用记录时返回 true；已存在或被跳过返回 false
     */
    private boolean mirrorFuelExpense(Long userId, Long vehicleId, FuelRecord r,
                                      Set<String> expenseOdometerKeys, Set<String> expenseAmountKeys) {
        String odoKey = odometerKey(r.getRecordDate(), r.getOdometerKm());
        String amountKey = expenseAmountKey(r.getRecordDate(), r.getTotalCost());
        if ((odoKey != null && expenseOdometerKeys.contains(odoKey))
            || (amountKey != null && expenseAmountKeys.contains(amountKey))) {
            return false;
        }
        try {
            Expense e = Expense.builder()
                .userId(userId)
                .vehicleId(vehicleId)
                .categoryCode(ExpenseCategoryService.CODE_FUEL)
                .occurredAt(r.getRecordDate())
                .amount(r.getTotalCost())
                .odometerKm(r.getOdometerKm() == null ? null : r.getOdometerKm().intValue())
                .metaJson(fuelMetaJson(r))
                .build();
            expenseRepository.save(e);
            if (odoKey != null) expenseOdometerKeys.add(odoKey);
            if (amountKey != null) expenseAmountKeys.add(amountKey);
            return true;
        } catch (Exception ex) {
            // 费用记录同步失败不影响加油记录本身（下次再导入同一文件会补上）
            log.warn("加油记录同步费用记录失败: userId={}, vehicleId={}, recordDate={}, odometerKm={}",
                userId, vehicleId, r.getRecordDate(), r.getOdometerKm(), ex);
            return false;
        }
    }

    private String fuelMetaJson(FuelRecord r) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("volumeL", r.getVolumeL());
        meta.put("pricePerL", r.getPricePerL());
        meta.put("isFull", r.isFull());
        meta.put("station", r.getStation());
        try {
            return objectMapper.writeValueAsString(meta);
        } catch (Exception e) {
            return null;
        }
    }

    private static void rememberKeys(Set<String> odoKeys, Set<String> amountKeys,
                                     java.time.LocalDate date, BigDecimal odometerKm,
                                     BigDecimal volumeL, BigDecimal totalCost) {
        String odoKey = odometerKey(date, odometerKm);
        if (odoKey != null) odoKeys.add(odoKey);
        String amountKey = amountKey(date, volumeL, totalCost);
        if (amountKey != null) amountKeys.add(amountKey);
    }

    /** 查重键 1：日期 + 里程（数值相等，忽略精度） */
    private static String odometerKey(java.time.LocalDate date, BigDecimal odometerKm) {
        if (date == null || odometerKm == null) return null;
        return date + "|" + normalizeNumber(odometerKm);
    }

    /** 查重键 2：日期 + 油量 + 总价（数值相等，忽略精度） */
    private static String amountKey(java.time.LocalDate date, BigDecimal volumeL, BigDecimal totalCost) {
        if (date == null || volumeL == null || totalCost == null) return null;
        return date + "|" + normalizeNumber(volumeL) + "|" + normalizeNumber(totalCost);
    }

    /** 费用记录（expenses）没有油量列，查重键用 日期 + 金额 */
    private static String expenseAmountKey(java.time.LocalDate date, BigDecimal amount) {
        if (date == null || amount == null) return null;
        return date + "|" + normalizeNumber(amount);
    }

    private static String normalizeNumber(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
