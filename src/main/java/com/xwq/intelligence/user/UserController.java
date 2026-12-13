package com.xwq.intelligence.user;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.user.dto.CreateUserRequest;
import com.xwq.intelligence.user.dto.ResetPasswordRequest;
import com.xwq.intelligence.user.dto.UpdateUserRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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

/**
 * 用户管理接口(仅 ADMIN)。
 * <p>修正前:类级 {@code @PreAuthorize("USER_READ_ALL")} 覆盖了所有方法,
 * 而 create/update/delete/unlock 各自需要更严格的权限。改为方法级注解,粒度更细。</p>
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** 修正 #19:缺省按 id 倒序,避免分页结果不稳定。 */
    @GetMapping
    @PreAuthorize("hasAuthority('USER_READ_ALL')")
    public ApiResponse<Page<UserDTO>> list(Pageable pageable) {
        if (pageable.getSort().isUnsorted()) {
            pageable = org.springframework.data.domain.PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "id"));
        }
        return ApiResponse.ok(userService.list(pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_READ_ALL')")
    public ApiResponse<UserDTO> get(@PathVariable Long id) {
        return ApiResponse.ok(userService.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('USER_CREATE')")
    public ApiResponse<UserDTO> create(@Valid @RequestBody CreateUserRequest req) {
        return ApiResponse.ok(userService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_UPDATE_ALL')")
    public ApiResponse<UserDTO> update(@PathVariable Long id,
                                       @Valid @RequestBody UpdateUserRequest req,
                                       @AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(userService.update(id, me.getId(), req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_DELETE')")
    public ApiResponse<Void> delete(@PathVariable Long id,
                                    @AuthenticationPrincipal UserPrincipal me) {
        userService.delete(id, me.getId());
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/unlock")
    @PreAuthorize("hasAuthority('USER_UNLOCK')")
    public ApiResponse<UserDTO> unlock(@PathVariable Long id) {
        return ApiResponse.ok(userService.unlock(id));
    }

    /**
     * 管理员重置用户密码（不需要旧密码）。
     * <p>权限沿用 {@code USER_UPDATE_ALL}：能改别人资料就能重置别人密码。
     * 允许重置自己，用于 ADMIN 忘记密码时自救。</p>
     */
    @PostMapping("/{id}/reset-password")
    @PreAuthorize("hasAuthority('USER_UPDATE_ALL')")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @Valid @RequestBody ResetPasswordRequest req) {
        userService.resetPassword(id, req.newPassword());
        return ApiResponse.ok();
    }
}
