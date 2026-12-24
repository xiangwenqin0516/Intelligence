package com.xwq.intelligence.plan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 待办事项新增/修改请求。
 */
public record TodoItemRequest(
    @NotBlank(message = "标题不能为空") @Size(max = 100) String title,
    @Size(max = 500) String note,
    @NotNull(message = "到期日不能为空") LocalDate dueDate,
    /** DOC / VEHICLE / BILL / SUBSCRIPTION / OTHER */
    @Size(max = 20) String category,
    /** NONE / MONTHLY / YEARLY */
    @Size(max = 10) String repeatType,
    Integer remindDays
) {}
