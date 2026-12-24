package com.xwq.intelligence.plan;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.plan.dto.TodoBoardResponse;
import com.xwq.intelligence.plan.dto.TodoItemRequest;
import com.xwq.intelligence.plan.dto.TodoItemResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 待办 / 到期清单接口。
 * <ul>
 *   <li>GET    /api/todos/board       待办看板（聚合 手动待办 + 周期账单 + 车辆保险 + 保养计划）</li>
 *   <li>GET    /api/todos             手动待办列表</li>
 *   <li>POST   /api/todos             新建</li>
 *   <li>PUT    /api/todos/{id}        修改</li>
 *   <li>POST   /api/todos/{id}/complete 完成（周期事项自动推期）</li>
 *   <li>DELETE /api/todos/{id}        删除</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/todos")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class TodoController {

    private final TodoService todoService;
    private final TodoBoardService boardService;

    @GetMapping("/board")
    public ApiResponse<TodoBoardResponse> board(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(boardService.board(me.getId()));
    }

    @GetMapping
    public ApiResponse<List<TodoItemResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(todoService.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<TodoItemResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody TodoItemRequest request) {
        return ApiResponse.ok(todoService.create(me.getId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<TodoItemResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody TodoItemRequest request) {
        return ApiResponse.ok(todoService.update(me.getId(), id, request));
    }

    @PostMapping("/{id}/complete")
    public ApiResponse<TodoItemResponse> complete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(todoService.complete(me.getId(), id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        todoService.delete(me.getId(), id);
        return ApiResponse.ok();
    }
}
