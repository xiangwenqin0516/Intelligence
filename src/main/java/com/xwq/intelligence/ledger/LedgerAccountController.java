package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerAccountRequest;
import com.xwq.intelligence.ledger.dto.LedgerAccountUpdateRequest;
import com.xwq.intelligence.ledger.dto.LedgerAccountResponse;
import com.xwq.intelligence.ledger.dto.LedgerBalanceDetail;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 记账本账户管理。
 * <p>余额不落库，由流水实时派生（见 {@link LedgerStatsService}）。</p>
 */
@RestController
@RequestMapping("/api/ledger/accounts")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_ACCOUNT_CRUD_OWN')")
public class LedgerAccountController {

    private final LedgerAccountService accountService;
    private final LedgerStatsService statsService;
    private final LedgerSeederService seederService;

    @GetMapping
    public ApiResponse<List<LedgerAccountResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        // 新用户首次进来时补上系统预置账户
        seederService.ensureSeeded(me.getId());
        return ApiResponse.ok(accountService.list(me.getId()));
    }

    @GetMapping("/{id}")
    public ApiResponse<LedgerAccountResponse> get(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(accountService.get(me.getId(), id));
    }

    /** 单账户余额明细，可指定截止日期回溯历史余额。 */
    @GetMapping("/{id}/balance")
    public ApiResponse<LedgerBalanceDetail> balance(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return ApiResponse.ok(statsService.accountBalance(me.getId(), id, asOf));
    }

    @PostMapping
    public ApiResponse<LedgerAccountResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerAccountRequest request) {
        return ApiResponse.ok(accountService.create(me.getId(), request));
    }

    /** 局部更新：null 字段表示不修改。 */
    @PutMapping("/{id}")
    public ApiResponse<LedgerAccountResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody LedgerAccountUpdateRequest request) {
        return ApiResponse.ok(accountService.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        accountService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }
}
