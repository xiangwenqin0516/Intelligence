package com.xwq.intelligence.plan.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 待办看板：把用户手动待办 + 周期账单 + 车辆保险 + 保养计划聚合在一起。
 */
public record TodoBoardResponse(List<Item> items, Summary summary) {

    /**
     * 一条待办视图。
     *
     * @param source   TODO（手动待办）/ BILL（周期账单）/ INSURANCE（车辆保险到期）/ MAINTENANCE（保养计划）
     * @param refId    对应来源的实体 id
     * @param category DOC / VEHICLE / BILL / SUBSCRIPTION / OTHER
     * @param status   OVERDUE / SOON / OK
     */
    public record Item(
        String source,
        Long refId,
        String title,
        String subtitle,
        LocalDate dueDate,
        Long daysLeft,
        String status,
        String category
    ) {}

    public record Summary(int overdue, int soon, int total) {}
}
