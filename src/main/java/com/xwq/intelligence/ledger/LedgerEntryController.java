package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerEntryRequest;
import com.xwq.intelligence.ledger.dto.LedgerEntryResponse;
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
 * 记账本流水管理（支出 / 收入 / 转账）。
 * <p>流水类型由后端按类别的 kind 推导，转账用 categoryCode = "TRANSFER" 显式指定。</p>
 */
@RestController
@RequestMapping("/api/ledger/entries")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_ENTRY_CRUD_OWN')")
public class LedgerEntryController {

    private final LedgerEntryService entryService;

    /**
     * 按条件查询流水，按发生日期倒序。
     *
     * @param from     起始日期（含）
     * @param to       结束日期（含）
     * @param category 类别代码
     * @param type     EXPENSE / INCOME / TRANSFER
     * @param account  账户 id（账户自身或转账对端都算命中）
     * @param keyword  描述 / 备注 / 商户 模糊匹配
     */
    @GetMapping
    public ApiResponse<List<LedgerEntryResponse>> list(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long account,
            @RequestParam(required = false) String keyword) {
        LedgerEntryService.EntryFilter filter = new LedgerEntryService.EntryFilter(
            from, to, category, type, account, keyword);
        return ApiResponse.ok(entryService.list(me.getId(), filter));
    }

    @GetMapping("/{id}")
    public ApiResponse<LedgerEntryResponse> get(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(entryService.get(me.getId(), id));
    }

    @PostMapping
    public ApiResponse<LedgerEntryResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody LedgerEntryRequest request) {
        return ApiResponse.ok(entryService.create(me.getId(), request));
    }

    /** 整条替换式更新：accountId / categoryCode / occurredAt / amount 均必填。 */
    @PutMapping("/{id}")
    public ApiResponse<LedgerEntryResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody LedgerEntryRequest request) {
        return ApiResponse.ok(entryService.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        entryService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }
}
