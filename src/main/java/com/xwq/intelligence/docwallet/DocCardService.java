package com.xwq.intelligence.docwallet;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.docwallet.dto.DocCardRequest;
import com.xwq.intelligence.docwallet.dto.DocCardResponse;
import com.xwq.intelligence.plan.TodoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 证件与卡包服务：CRUD + 号码掩码/明文揭示 + 待办看板数据来源。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocCardService {

    private static final Map<String, String> DOC_TYPE_LABELS = Map.of(
        "ID_CARD", "身份证",
        "PASSPORT", "护照",
        "DRIVER_LICENSE", "驾驶证",
        "BANK_CARD", "银行卡",
        "SOCIAL_SECURITY", "社保卡",
        "VEHICLE_LICENSE", "行驶证",
        "OTHER", "其他"
    );
    private static final int REMIND_MIN = 1;
    private static final int REMIND_MAX = 365;
    private static final int DEFAULT_REMIND_DAYS = 60;

    private final DocCardRepository repository;

    @Transactional(readOnly = true)
    public List<DocCardResponse> list(Long userId) {
        LocalDate today = LocalDate.now();
        return repository.findByUserIdOrderByIdAsc(userId).stream()
            .sorted(Comparator
                .comparing(DocCard::getExpiresAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DocCard::getId, Comparator.reverseOrder()))
            .map(c -> toResponse(c, today))
            .toList();
    }

    @Transactional
    public DocCardResponse create(Long userId, DocCardRequest req) {
        DocCard c = DocCard.builder()
            .userId(userId)
            .name(req.name().trim())
            .docType(normalizeDocType(req.docType(), "OTHER"))
            .holderName(trimToNull(req.holderName()))
            .number(trimToNull(req.number()))
            .issuedAt(req.issuedAt())
            .expiresAt(req.expiresAt())
            .remindDays(normalizeRemindDays(req.remindDays(), DEFAULT_REMIND_DAYS))
            .enabled(req.enabled() == null || req.enabled())
            .notes(trimToNull(req.notes()))
            .build();
        c = repository.save(c);
        return toResponse(c, LocalDate.now());
    }

    @Transactional
    public DocCardResponse update(Long userId, Long id, DocCardRequest req) {
        DocCard c = require(userId, id);
        c.setName(req.name().trim());
        c.setDocType(normalizeDocType(req.docType(), c.getDocType()));
        c.setHolderName(trimToNull(req.holderName()));
        // number：null = 保持原号码不变；空字符串 = 清空；非空 = 替换
        if (req.number() != null) {
            String n = req.number().trim();
            c.setNumber(n.isEmpty() ? null : n);
        }
        c.setIssuedAt(req.issuedAt());
        c.setExpiresAt(req.expiresAt());
        if (req.remindDays() != null) {
            c.setRemindDays(normalizeRemindDays(req.remindDays(), DEFAULT_REMIND_DAYS));
        }
        if (req.enabled() != null) c.setEnabled(req.enabled());
        c.setNotes(trimToNull(req.notes()));
        c = repository.save(c);
        return toResponse(c, LocalDate.now());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(require(userId, id));
    }

    /** 获取明文号码（写操作日志，与保管箱 reveal 行为一致）。 */
    @Transactional(readOnly = true)
    public String revealNumber(Long userId, Long id) {
        DocCard c = require(userId, id);
        String number = c.getNumber();
        if (number == null || number.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该证件没有填写号码");
        }
        log.info("DOC_CARD_REVEAL userId={} cardId={}", userId, id);
        return number;
    }

    @Transactional(readOnly = true)
    public DocCard require(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "证件不存在"));
    }

    /** 证件类型中文名：身份证/护照/驾驶证/银行卡/社保卡/行驶证/其他 */
    public static String docTypeLabel(String docType) {
        return docType == null ? "其他" : DOC_TYPE_LABELS.getOrDefault(docType, "其他");
    }

    public DocCardResponse toResponse(DocCard c, LocalDate today) {
        String number = c.getNumber();
        boolean hasNumber = number != null && !number.isBlank();
        String masked = !hasNumber
            ? null
            : (number.length() <= 4 ? "****" : "****" + number.substring(number.length() - 4));
        LocalDate expiresAt = c.getExpiresAt();
        Long daysLeft = expiresAt == null ? null : ChronoUnit.DAYS.between(today, expiresAt);
        String status = daysLeft == null ? "OK" : TodoService.statusOf(daysLeft, c.getRemindDays());
        return new DocCardResponse(
            c.getId(), c.getName(), c.getDocType(), docTypeLabel(c.getDocType()),
            c.getHolderName(), hasNumber, masked, c.getIssuedAt(), expiresAt,
            daysLeft, status, c.getRemindDays(), c.isEnabled(), c.getNotes()
        );
    }

    static String normalizeDocType(String docType, String fallback) {
        if (docType == null || docType.isBlank()) return fallback;
        String t = docType.trim().toUpperCase();
        if (!DOC_TYPE_LABELS.containsKey(t)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的证件类型：" + docType);
        }
        return t;
    }

    static int normalizeRemindDays(Integer remindDays, int fallback) {
        if (remindDays == null) return fallback;
        return Math.max(REMIND_MIN, Math.min(REMIND_MAX, remindDays));
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
