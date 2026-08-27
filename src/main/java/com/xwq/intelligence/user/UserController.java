package com.xwq.intelligence.user;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.user.dto.CreateUserRequest;
import com.xwq.intelligence.user.dto.UpdateUserRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
 * 用户管理接口（仅 ADMIN）。
 */
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasAuthority('USER_READ_ALL')")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public ApiResponse<Page<UserDTO>> list(Pageable pageable) {
        return ApiResponse.ok(userService.list(pageable));
    }

    @GetMapping("/{id}")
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
}
