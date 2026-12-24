package com.xwq.intelligence.plan;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.docwallet.DocCardService;
import com.xwq.intelligence.docwallet.dto.DocCardResponse;
import com.xwq.intelligence.expense.Expense;
import com.xwq.intelligence.expense.ExpenseRepository;
import com.xwq.intelligence.fuel.Vehicle;
import com.xwq.intelligence.fuel.VehicleRepository;
import com.xwq.intelligence.plan.dto.MaintenancePlanResponse;
import com.xwq.intelligence.plan.dto.RecurringBillResponse;
import com.xwq.intelligence.plan.dto.TodoBoardResponse;
import com.xwq.intelligence.subscription.SubscriptionService;
import com.xwq.intelligence.subscription.dto.SubscriptionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 待办看板：把「用户手动待办 + 周期账单 + 车辆保险到期 + 保养计划 + 订阅续费 + 证件到期」聚合成一个按紧急程度排好序的列表。
 * <p>周期账单在这里顺带物化（到期的自动入账）。</p>
 */
@Service
@RequiredArgsConstructor
public class TodoBoardService {

    /** 非手动待办（账单/保险/保养）进入看板的提前天数 */
    private static final int WINDOW_DAYS = 30;
    /** 车辆费用类别里「保险」的 code（与 ExpenseCategoryService.CODE_INSURANCE 一致） */
    private static final String CATEGORY_INSURANCE = "INSURANCE";

    private final TodoService todoService;
    private final RecurringBillService billService;
    private final MaintenancePlanService planService;
    private final VehicleRepository vehicleRepository;
    private final ExpenseRepository expenseRepository;
    private final SubscriptionService subscriptionService;
    private final DocCardService docCardService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public TodoBoardResponse board(Long userId) {
        LocalDate today = LocalDate.now();
        List<TodoBoardResponse.Item> items = new ArrayList<>();

        // 1. 手动待办（未完成）
        for (TodoItem t : todoService.entities(userId)) {
            if (t.isDone()) continue;
            long days = ChronoUnit.DAYS.between(today, t.getDueDate());
            items.add(new TodoBoardResponse.Item(
                "TODO", t.getId(), t.getTitle(), t.getNote(), t.getDueDate(), days,
                TodoService.statusOf(days, t.getRemindDays()), t.getCategory()
            ));
        }

        // 2. 周期账单（先物化到期自动账单）
        for (RecurringBillResponse b : billService.listAndMaterialize(userId)) {
            if (!b.enabled() || b.daysLeft() == null) continue;
            if (b.daysLeft() > WINDOW_DAYS) continue;
            String sub = "¥ " + b.amount().toPlainString()
                + (b.accountName() == null || b.accountName().isEmpty() ? "" : " · " + b.accountName())
                + (b.autoCreate() ? "" : " · 待确认");
            items.add(new TodoBoardResponse.Item(
                "BILL", b.id(), b.name(), sub, b.nextDueDate(), b.daysLeft(),
                TodoService.statusOf(b.daysLeft(), 7), "BILL"
            ));
        }

        // 3. 车辆保险到期（取每辆车最近一条带 endDate 的保险费用）
        for (Vehicle v : vehicleRepository.findByUserIdOrderByCreatedAtDesc(userId)) {
            InsuranceInfo ins = latestInsurance(userId, v.getId());
            if (ins == null) continue;
            long days = ChronoUnit.DAYS.between(today, ins.endDate());
            if (days > WINDOW_DAYS) continue;
            String sub = (ins.company() == null || ins.company().isBlank() ? "" : ins.company() + " · ") + "车辆保险";
            items.add(new TodoBoardResponse.Item(
                "INSURANCE", v.getId(), v.getName() + " · 保险到期", sub,
                ins.endDate(), days, TodoService.statusOf(days, WINDOW_DAYS), "VEHICLE"
            ));
        }

        // 4. 保养计划（只收 SOON / OVERDUE）
        for (MaintenancePlanResponse p : planService.list(userId)) {
            if (!p.enabled() || "OK".equals(p.status())) continue;
            String sub = maintenanceSubtitle(p);
            items.add(new TodoBoardResponse.Item(
                "MAINTENANCE", p.id(), p.vehicleName() + " · " + p.name(), sub,
                p.nextDueDate(), p.daysLeft(), p.status(), "VEHICLE"
            ));
        }

        // 5. 订阅与会员（已启用、有下次续费日、且进入提醒窗口）
        for (SubscriptionResponse s : subscriptionService.list(userId)) {
            if (!s.enabled() || s.nextRenewAt() == null || s.daysLeft() == null) continue;
            if (s.daysLeft() > s.remindDays()) continue;
            String sub = "¥ " + (s.amount() == null ? "0" : s.amount().toPlainString())
                + " · " + SubscriptionService.cycleLabel(s.cycle())
                + (s.autoRenew() ? " · 自动续费" : "");
            items.add(new TodoBoardResponse.Item(
                "SUBSCRIPTION", s.id(), s.name(), sub, s.nextRenewAt(), s.daysLeft(),
                TodoService.statusOf(s.daysLeft(), s.remindDays()), "SUBSCRIPTION"
            ));
        }

        // 6. 证件到期（已启用、有到期日、且进入提醒窗口）
        for (DocCardResponse c : docCardService.list(userId)) {
            if (!c.enabled() || c.expiresAt() == null || c.daysLeft() == null) continue;
            if (c.daysLeft() > c.remindDays()) continue;
            String holder = c.holderName() == null || c.holderName().isBlank() ? "" : " · " + c.holderName();
            String sub = c.docTypeLabel() + holder;
            items.add(new TodoBoardResponse.Item(
                "DOCUMENT", c.id(), c.name(), sub, c.expiresAt(), c.daysLeft(),
                TodoService.statusOf(c.daysLeft(), c.remindDays()), "DOCUMENT"
            ));
        }

        items.sort(Comparator
            .comparingInt((TodoBoardResponse.Item i) -> statusRank(i.status()))
            .thenComparingInt(i -> i.daysLeft() == null ? 1 : 0)
            .thenComparingLong(i -> i.daysLeft() == null ? Long.MAX_VALUE : i.daysLeft())
            .thenComparing(i -> i.title() == null ? "" : i.title()));

        int overdue = 0, soon = 0;
        for (TodoBoardResponse.Item i : items) {
            if ("OVERDUE".equals(i.status())) overdue++;
            else if ("SOON".equals(i.status())) soon++;
        }
        return new TodoBoardResponse(items, new TodoBoardResponse.Summary(overdue, soon, items.size()));
    }

    private static int statusRank(String status) {
        if ("OVERDUE".equals(status)) return 0;
        if ("SOON".equals(status)) return 1;
        return 2;
    }

    private static String maintenanceSubtitle(MaintenancePlanResponse p) {
        StringBuilder sb = new StringBuilder();
        if (p.kmLeft() != null) {
            sb.append(p.kmLeft() >= 0 ? "还有 " + p.kmLeft() + " km" : "已超 " + (-p.kmLeft()) + " km");
        }
        if (p.daysLeft() != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(p.daysLeft() >= 0 ? "还剩 " + p.daysLeft() + " 天" : "已超 " + (-p.daysLeft()) + " 天");
        }
        return sb.length() == 0 ? "保养计划" : sb.toString();
    }

    private record InsuranceInfo(LocalDate endDate, String company) {}

    private InsuranceInfo latestInsurance(Long userId, Long vehicleId) {
        List<Expense> list = expenseRepository
            .findByUserIdAndVehicleIdAndCategoryCodeOrderByOccurredAtDescIdDesc(userId, vehicleId, CATEGORY_INSURANCE);
        for (Expense e : list) {
            Map<String, Object> meta = parseMeta(e.getMetaJson());
            Object raw = meta.get("endDate");
            if (raw == null) continue;
            try {
                LocalDate d = LocalDate.parse(String.valueOf(raw).trim().length() > 10
                    ? String.valueOf(raw).trim().substring(0, 10)
                    : String.valueOf(raw).trim());
                Object company = meta.get("company");
                return new InsuranceInfo(d, company == null ? null : String.valueOf(company));
            } catch (Exception ignored) {
                // 解析不了就试下一条
            }
        }
        return null;
    }

    private Map<String, Object> parseMeta(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
