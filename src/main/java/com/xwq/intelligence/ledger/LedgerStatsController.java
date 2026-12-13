package com.xwq.intelligence.ledger;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.ledger.dto.LedgerStatsResponse;
import com.xwq.intelligence.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 记账本统计。
 * <p>所有聚合口径：转账不计入收入/支出总额，但会体现在账户余额上。</p>
 */
@RestController
@RequestMapping("/api/ledger/stats")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('LEDGER_STATS_OWN')")
public class LedgerStatsController {

    private final LedgerStatsService statsService;

    /**
     * 区间统计。
     *
     * @param from      起始日期（含），不传则取最早一笔流水的日期
     * @param to        结束日期（含），不传则取最晚一笔流水的日期
     * @param accountId 账户过滤（账户自身或转账对端都算命中），不传则统计全部
     */
    @GetMapping
    public ApiResponse<LedgerStatsResponse> stats(
            @AuthenticationPrincipal UserPrincipal me,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long accountId) {
        return ApiResponse.ok(statsService.stats(me.getId(), from, to, accountId));
    }
}
