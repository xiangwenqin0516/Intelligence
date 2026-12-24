package com.xwq.intelligence.plan;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 周期账单日期推算（{@link RecurringBillService#computeNextDue} / {@link RecurringBillService#advance}）单元测试。
 */
class RecurringBillDateTest {

    @Test
    void computeNextDue_monthly_rolls_into_next_month_when_day_passed() {
        LocalDate today = LocalDate.of(2026, 12, 24);
        assertEquals(LocalDate.of(2027, 1, 15),
            RecurringBillService.computeNextDue(today, "MONTHLY", 15, 1));
        // 当天到期：仍是今天
        assertEquals(LocalDate.of(2026, 12, 24),
            RecurringBillService.computeNextDue(today, "MONTHLY", 24, 1));
        // 当天还没到
        assertEquals(LocalDate.of(2026, 12, 31),
            RecurringBillService.computeNextDue(today, "MONTHLY", 31, 1));
    }

    @Test
    void computeNextDue_yearly_rolls_into_next_year_when_date_passed() {
        LocalDate today = LocalDate.of(2026, 12, 24);
        assertEquals(LocalDate.of(2027, 5, 3),
            RecurringBillService.computeNextDue(today, "YEARLY", 3, 5));
        assertEquals(LocalDate.of(2026, 12, 24),
            RecurringBillService.computeNextDue(today, "YEARLY", 24, 12));
    }

    @Test
    void advance_monthly_clamps_to_end_of_short_month() {
        assertEquals(LocalDate.of(2026, 2, 28),
            RecurringBillService.advance("MONTHLY", 31, 1, LocalDate.of(2026, 1, 31)));
        assertEquals(LocalDate.of(2028, 2, 29),
            RecurringBillService.advance("MONTHLY", 31, 1, LocalDate.of(2028, 1, 31)));
        assertEquals(LocalDate.of(2027, 1, 15),
            RecurringBillService.advance("MONTHLY", 15, 12, LocalDate.of(2026, 12, 15)));
    }

    @Test
    void advance_yearly_keeps_month_and_day() {
        assertEquals(LocalDate.of(2027, 3, 5),
            RecurringBillService.advance("YEARLY", 5, 3, LocalDate.of(2026, 3, 5)));
        // 2 月 29 日在平年收敛到 2 月 28 日
        assertEquals(LocalDate.of(2025, 2, 28),
            RecurringBillService.advance("YEARLY", 29, 2, LocalDate.of(2024, 2, 29)));
    }

    @Test
    void initialNextDue_skips_first_period_when_auto_and_due_today() {
        LocalDate today = LocalDate.of(2026, 12, 24);
        // 今天恰好是账单日且开启自动入账 → 首期顺延到下一期
        assertEquals(LocalDate.of(2027, 1, 24),
            RecurringBillService.initialNextDue(today, "MONTHLY", 24, 12, null, true));
        // 按年同理
        assertEquals(LocalDate.of(2027, 12, 24),
            RecurringBillService.initialNextDue(today, "YEARLY", 24, 12, null, true));
        // 显式传入今天也一样顺延
        assertEquals(LocalDate.of(2027, 1, 24),
            RecurringBillService.initialNextDue(today, "MONTHLY", 24, 12, today, true));
        // 手动确认的账单不受影响，仍保留今天
        assertEquals(today,
            RecurringBillService.initialNextDue(today, "MONTHLY", 24, 12, null, false));
        // 首期不在今天时不做任何改动
        assertEquals(LocalDate.of(2027, 1, 15),
            RecurringBillService.initialNextDue(today, "MONTHLY", 15, 1, null, true));
        // 显式传入更早的日期保留补记语义
        assertEquals(LocalDate.of(2026, 11, 24),
            RecurringBillService.initialNextDue(today, "MONTHLY", 24, 12, LocalDate.of(2026, 11, 24), true));
    }

    @Test
    void defaultPaymentOf_maps_account_types() {
        assertEquals("CASH", RecurringBillService.defaultPaymentOf("CASH"));
        assertEquals("WECHAT", RecurringBillService.defaultPaymentOf("WECHAT"));
        assertEquals("ALIPAY", RecurringBillService.defaultPaymentOf("ALIPAY"));
        assertEquals("CARD", RecurringBillService.defaultPaymentOf("BANK_CARD"));
        assertEquals("CARD", RecurringBillService.defaultPaymentOf("CREDIT_CARD"));
        assertEquals("OTHER", RecurringBillService.defaultPaymentOf("OTHER"));
        assertEquals("OTHER", RecurringBillService.defaultPaymentOf(null));
    }
}
