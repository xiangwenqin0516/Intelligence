package com.xwq.intelligence.ledger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.ledger.dto.LedgerCategoryRequest;
import com.xwq.intelligence.ledger.dto.LedgerCategoryUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerCategoryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 类别服务：每个用户独立的字典，系统预置 + 用户自定义。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerCategoryService {

    private final LedgerCategoryRepository categoryRepository;
    private final LedgerEntryRepository entryRepository;
    private final LedgerStatsService statsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public record PresetCategory(String code, String name, String icon, String kind,
                                 int sortOrder, String metaSchema) {}

    /** 系统预置类别：12 个支出 + 8 个收入 */
    public static final List<PresetCategory> PRESETS = List.of(
        // 支出
        new PresetCategory("FOOD", "餐饮", "🍜", LedgerConstants.KIND_EXPENSE, 10, LedgerMetaSchema.EMPTY),
        new PresetCategory("TRANSPORT", "交通", "🚌", LedgerConstants.KIND_EXPENSE, 20, LedgerMetaSchema.EMPTY),
        new PresetCategory("SHOPPING", "购物", "🛒", LedgerConstants.KIND_EXPENSE, 30, LedgerMetaSchema.SHOPPING),
        new PresetCategory("HOME", "居家", "🏠", LedgerConstants.KIND_EXPENSE, 40, LedgerMetaSchema.EMPTY),
        new PresetCategory("HEALTH", "医疗", "💊", LedgerConstants.KIND_EXPENSE, 50, LedgerMetaSchema.EMPTY),
        new PresetCategory("ENTERTAIN", "娱乐", "🎬", LedgerConstants.KIND_EXPENSE, 60, LedgerMetaSchema.EMPTY),
        new PresetCategory("COMM", "通讯", "📱", LedgerConstants.KIND_EXPENSE, 70, LedgerMetaSchema.EMPTY),
        new PresetCategory("EDUCATION", "教育", "📚", LedgerConstants.KIND_EXPENSE, 80, LedgerMetaSchema.EDUCATION),
        new PresetCategory("SOCIAL", "人情", "🎁", LedgerConstants.KIND_EXPENSE, 90, LedgerMetaSchema.SOCIAL),
        new PresetCategory("TRAVEL", "旅行", "✈️", LedgerConstants.KIND_EXPENSE, 100, LedgerMetaSchema.TRAVEL),
        new PresetCategory("SPORT", "运动", "⚽", LedgerConstants.KIND_EXPENSE, 110, LedgerMetaSchema.EMPTY),
        new PresetCategory("OTHER_EXP", "其他", "📦", LedgerConstants.KIND_EXPENSE, 199, LedgerMetaSchema.EMPTY),
        // 收入
        new PresetCategory("SALARY", "工资", "💼", LedgerConstants.KIND_INCOME, 10, LedgerMetaSchema.EMPTY),
        new PresetCategory("BONUS", "奖金", "🏆", LedgerConstants.KIND_INCOME, 20, LedgerMetaSchema.EMPTY),
        new PresetCategory("REIMBURSE", "报销", "🧾", LedgerConstants.KIND_INCOME, 30, LedgerMetaSchema.EMPTY),
        new PresetCategory("INVEST", "理财收益", "📈", LedgerConstants.KIND_INCOME, 40, LedgerMetaSchema.EMPTY),
        new PresetCategory("PART_TIME", "兼职", "💻", LedgerConstants.KIND_INCOME, 50, LedgerMetaSchema.EMPTY),
        new PresetCategory("RED_PACKET", "红包", "🧧", LedgerConstants.KIND_INCOME, 60, LedgerMetaSchema.EMPTY),
        new PresetCategory("REFUND", "退款", "↩️", LedgerConstants.KIND_INCOME, 70, LedgerMetaSchema.EMPTY),
        new PresetCategory("OTHER_INC", "其他收入", "➕", LedgerConstants.KIND_INCOME, 199, LedgerMetaSchema.EMPTY)
    );

    @Transactional(readOnly = true)
    public List<LedgerCategoryResponse> list(Long userId, String kind) {
        List<LedgerCategory> cats = (kind == null || kind.isBlank())
            ? categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId)
            : categoryRepository.findByUserIdAndKindOrderBySortOrderAscIdAsc(userId, kind);
        if (cats.isEmpty()) return List.of();

        Map<String, Long> counts = statsService.computeEntryCountsByCategory(userId);
        Map<String, BigDecimal> amounts = statsService.computeAmountsByCategory(userId);

        List<LedgerCategoryResponse> out = new ArrayList<>(cats.size());
        for (LedgerCategory c : cats) {
            out.add(toDto(c, counts.getOrDefault(c.getCode(), 0L),
                amounts.getOrDefault(c.getCode(), BigDecimal.ZERO)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public LedgerCategory require(Long userId, String code) {
        return categoryRepository.findByUserIdAndCode(userId, code)
            .orElseThrow(() -> new BusinessException(ErrorCode.LEDGER_CATEGORY_NOT_FOUND, "类别不存在"));
    }

    @Transactional
    public LedgerCategoryResponse create(Long userId, LedgerCategoryRequest req) {
        String code = req.code() == null ? null : req.code().trim().toUpperCase();
        if (code == null || code.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "类别代码不能为空");
        }
        if (categoryRepository.existsByUserIdAndCode(userId, code)) {
            throw new BusinessException(ErrorCode.CONFLICT, "类别代码已存在");
        }
        String kind = req.kind() == null ? LedgerConstants.KIND_EXPENSE : req.kind();
        validateMetaSchema(req.metaSchema());

        LedgerCategory c = LedgerCategory.builder()
            .userId(userId)
            .code(code)
            .name(req.name().trim())
            .icon(req.icon())
            .kind(kind)
            .sortOrder(req.sortOrder() == null ? 500 : req.sortOrder())
            .isSystem(false)
            .metaSchema(req.metaSchema() == null || req.metaSchema().isBlank()
                ? LedgerMetaSchema.EMPTY : req.metaSchema())
            .build();
        c = categoryRepository.save(c);
        return toDto(c, 0L, BigDecimal.ZERO);
    }

    @Transactional
    public LedgerCategoryResponse update(Long userId, String code, LedgerCategoryUpdateRequest req) {
        LedgerCategory c = require(userId, code);
        if (req.name() != null && !req.name().isBlank()) c.setName(req.name().trim());
        if (req.icon() != null) c.setIcon(req.icon());
        if (req.kind() != null && !req.kind().isBlank()) {
            // 改 kind 会影响已有流水的类型语义，只允许在没有流水时改
            if (!entryRepository.findByUserIdAndCategoryCode(userId, code).isEmpty()) {
                throw new BusinessException(ErrorCode.LEDGER_CATEGORY_HAS_ENTRIES,
                    "该类别下已有流水，不能改变收支类型");
            }
            c.setKind(req.kind());
        }
        if (req.sortOrder() != null) c.setSortOrder(req.sortOrder());
        if (req.metaSchema() != null) {
            validateMetaSchema(req.metaSchema());
            c.setMetaSchema(req.metaSchema());
        }
        c = categoryRepository.save(c);
        return toDto(c,
            statsService.computeEntryCountsByCategory(userId).getOrDefault(c.getCode(), 0L),
            statsService.computeAmountsByCategory(userId).getOrDefault(c.getCode(), BigDecimal.ZERO));
    }

    /** 删除自定义类别（系统类别不可删；类别下有流水也不可删）。 */
    @Transactional
    public void delete(Long userId, String code) {
        LedgerCategory c = require(userId, code);
        if (c.isSystem()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "系统预置类别不可删除");
        }
        if (!entryRepository.findByUserIdAndCategoryCode(userId, code).isEmpty()) {
            throw new BusinessException(ErrorCode.LEDGER_CATEGORY_HAS_ENTRIES,
                "该类别下已有流水，不能删除");
        }
        categoryRepository.delete(c);
    }

    /** 幂等预置系统类别（已有则跳过）。 */
    @Transactional
    public void seedPresetsForUser(Long userId) {
        if (!categoryRepository.findByUserIdOrderBySortOrderAscIdAsc(userId).isEmpty()) {
            return;
        }
        for (PresetCategory p : PRESETS) {
            categoryRepository.save(LedgerCategory.builder()
                .userId(userId)
                .code(p.code())
                .name(p.name())
                .icon(p.icon())
                .kind(p.kind())
                .sortOrder(p.sortOrder())
                .isSystem(true)
                .metaSchema(p.metaSchema())
                .build());
        }
        log.info("Seeded {} ledger categories for userId={}", PRESETS.size(), userId);
    }

    private void validateMetaSchema(String metaSchema) {
        if (metaSchema == null || metaSchema.isBlank()) return;
        try {
            objectMapper.readTree(metaSchema);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "metaSchema 不是合法 JSON");
        }
    }

    public LedgerCategoryResponse toDto(LedgerCategory c, long entryCount, BigDecimal amountSpent) {
        return new LedgerCategoryResponse(
            c.getId(), c.getCode(), c.getName(), c.getIcon(), c.getKind(),
            c.getSortOrder(), c.isSystem(), c.getMetaSchema(),
            entryCount, amountSpent
        );
    }
}
