package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerQuickParseRequest;
import com.xwq.intelligence.ledger.dto.LedgerQuickParseResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 粘贴一句话自动记账（解析接口）。
 * <ul>
 *   <li>POST /api/ledger/quick-parse  文本 → 流水草稿（金额/类别/账户/支付方式/日期/摘要）</li>
 * </ul>
 * <p>用户确认后仍需调 POST /api/ledger/entries 保存。</p>
 */
@RestController
@RequestMapping("/api/ledger/quick-parse")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_ENTRY_CRUD_OWN')")
public class LedgerQuickParseController {

    private final LedgerQuickParseService service;

    @PostMapping
    public ApiResponse<LedgerQuickParseResponse> parse(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerQuickParseRequest request) {
        return ApiResponse.ok(service.parse(me.getId(), request.text()));
    }
}
