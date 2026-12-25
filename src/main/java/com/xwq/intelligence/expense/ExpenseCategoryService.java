package com.xwq.intelligence.expense;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExpenseCategoryService {

    private final ExpenseCategoryRepository categoryRepository;
    private final ExpenseRepository expenseRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public static final String CODE_FUEL = "FUEL";
    public static final String CODE_INSURANCE = "INSURANCE";
    public static final String CODE_MAINTENANCE = "MAINTENANCE";
    public static final String CODE_PARKING = "PARKING";
    public static final String CODE_TOLL = "TOLL";
    public static final String CODE_OTHER = "OTHER";

    /** 系统预置类别（按 sortOrder 排序） */
    public static final List<PresetCategory> PRESETS = List.of(
        new PresetCategory(CODE_FUEL, "加油", "⛽", 10, MetaFieldSchema.FUEL),
        new PresetCategory(CODE_INSURANCE, "保险", "🛡️", 20, MetaFieldSchema.INSURANCE),
        new PresetCategory(CODE_MAINTENANCE, "保养维修", "🔧", 30, MetaFieldSchema.MAINTENANCE),
        new PresetCategory(CODE_PARKING, "停车", "🅿️", 40, MetaFieldSchema.PARKING),
        new PresetCategory(CODE_TOLL, "过路", "🛣️", 50, MetaFieldSchema.TOLL),
        new PresetCategory(CODE_OTHER, "其他", "💰", 99, MetaFieldSchema.OTHER)
    );

    public record PresetCategory(String code, String name, String icon, int sortOrder, String metaSchema) {}

    @Transactional(readOnly = true)
    public List<ExpenseCategory> list(Long userId) {
        return categoryRepository.findByUserIdOrderBySortOrderAsc(userId);
    }

    @Transactional(readOnly = true)
    public ExpenseCategory get(Long userId, String code) {
        return categoryRepository.findByUserIdAndCode(userId, code)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Category not found"));
    }

    /**
     * 给新用户预置 6 个系统类别。
     * <p>由 DataSeeder 在系统启动时调用，或用户首次访问时懒加载。</p>
     */
    @Transactional
    public void seedPresetsForUser(Long userId) {
        if (categoryRepository.findByUserIdOrderBySortOrderAsc(userId).size() > 0) {
            return;  // 已有，跳过
        }
        for (PresetCategory p : PRESETS) {
            ExpenseCategory c = ExpenseCategory.builder()
                .userId(userId)
                .code(p.code())
                .name(p.name())
                .icon(p.icon())
                .sortOrder(p.sortOrder())
                .isSystem(true)
                .metaSchema(p.metaSchema())
                .build();
            categoryRepository.save(c);
        }
        log.info("Seeded {} expense categories for userId={}", PRESETS.size(), userId);
    }

    @Transactional
    public ExpenseCategory create(Long userId, String code, String name, String icon,
                                  String metaSchemaJson) {
        if (code == null || code.isBlank() || name == null || name.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "code 和 name 不能为空");
        }
        // H9: 先归一化再查重并落库（此前用原始 code 查重、落库才 toUpperCase，大小写不同会撞唯一索引 500）
        String normalizedCode = code.trim().toUpperCase(java.util.Locale.ROOT);
        String trimmedName = name.trim();
        if (normalizedCode.length() > 50 || trimmedName.length() > 50) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "code 和 name 最长 50 个字符");
        }
        if (icon != null && icon.length() > 20) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "icon 最长 20 个字符");
        }
        if (categoryRepository.existsByUserIdAndCode(userId, normalizedCode)) {
            throw new BusinessException(ErrorCode.CONFLICT, "类别代码已存在");
        }
        // 校验 metaSchema 是合法 JSON（即使是空对象也 OK）
        if (metaSchemaJson != null && !metaSchemaJson.isBlank()) {
            try {
                objectMapper.readTree(metaSchemaJson);
            } catch (JsonProcessingException e) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "metaSchema 不是合法 JSON");
            }
        }
        ExpenseCategory c = ExpenseCategory.builder()
            .userId(userId)
            .code(normalizedCode)
            .name(trimmedName)
            .icon(icon)
            .sortOrder(100 + (int) (System.currentTimeMillis() % 1000))  // 自定义放后面
            .isSystem(false)
            .metaSchema(metaSchemaJson != null ? metaSchemaJson : "{\"fields\":[]}")
            .build();
        return categoryRepository.save(c);
    }

    @Transactional
    public ExpenseCategory update(Long userId, String code, String name, String icon,
                                  String metaSchemaJson) {
        ExpenseCategory c = get(userId, code);
        // 系统类别不允许改 code（避免破坏现有数据）
        if (name != null) {
            String trimmedName = name.trim();
            if (trimmedName.isEmpty() || trimmedName.length() > 50) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "name 需为 1-50 个字符");
            }
            c.setName(trimmedName);
        }
        if (icon != null) {
            if (icon.length() > 20) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "icon 最长 20 个字符");
            }
            c.setIcon(icon);
        }
        if (metaSchemaJson != null) {
            try {
                objectMapper.readTree(metaSchemaJson);
            } catch (JsonProcessingException e) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "metaSchema 不是合法 JSON");
            }
            c.setMetaSchema(metaSchemaJson);
        }
        return categoryRepository.save(c);
    }

    /**
     * 删除自定义类别（系统类别不允许删除）。
     */
    @Transactional
    public void delete(Long userId, String code) {
        ExpenseCategory c = get(userId, code);
        if (c.isSystem()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "系统预置类别不可删除");
        }
        // M5: 类别下还有费用时禁止删除，避免产生无法归属的孤儿费用
        if (!expenseRepository.findByUserIdAndCategoryCode(userId, c.getCode()).isEmpty()) {
            throw new BusinessException(ErrorCode.CONFLICT, "该类别下已有费用记录，不能删除");
        }
        categoryRepository.delete(c);
    }
}
