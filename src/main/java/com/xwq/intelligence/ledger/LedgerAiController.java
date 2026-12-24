package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerAskRequest;
import com.xwq.intelligence.ledger.dto.LedgerAskResponse;
import com.xwq.intelligence.ledger.dto.LedgerOcrParseResponse;
import com.xwq.intelligence.ledger.dto.LedgerReportResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

/**
 * 记账 AI 入口：图片 OCR 记账 / 自然语言问账 / 周报月报。
 * <ul>
 *   <li>POST /api/ledger/quick-parse-image  图片 → OCR 文字 → 流水草稿</li>
 *   <li>POST /api/ledger/ask                自然语言问账（LLM 解析区间 + 本地兜底）</li>
 *   <li>GET  /api/ledger/report             周报 / 月报</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/ledger")
@RequiredArgsConstructor
public class LedgerAiController {

    private final LedgerAiService service;

    @PostMapping(value = "/quick-parse-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('LEDGER_ENTRY_CRUD_OWN')")
    public ApiResponse<LedgerOcrParseResponse> quickParseImage(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestPart("image") MultipartFile image) {
        return ApiResponse.ok(service.quickParseImage(me.getId(), image));
    }

    @PostMapping("/ask")
    @PreAuthorize("hasAuthority('LEDGER_STATS_OWN')")
    public ApiResponse<LedgerAskResponse> ask(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerAskRequest request) {
        return ApiResponse.ok(service.ask(me.getId(), request.question()));
    }

    @GetMapping("/report")
    @PreAuthorize("hasAuthority('LEDGER_STATS_OWN')")
    public ApiResponse<LedgerReportResponse> report(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false) String period,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(service.report(me.getId(), period, date));
    }
}
