package com.xwq.intelligence.user.group;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.user.group.dto.AddMemberRequest;
import com.xwq.intelligence.user.group.dto.UserGroupDTO;
import com.xwq.intelligence.user.group.dto.UserGroupRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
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
 * 用户组管理（仅 ADMIN）。
 */
@RestController
@RequestMapping("/api/groups")
@PreAuthorize("hasAuthority('GROUP_READ')")
public class UserGroupController {

    private final UserGroupService service;

    public UserGroupController(UserGroupService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<UserGroupDTO>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    public ApiResponse<UserGroupDTO> get(@PathVariable Long id) {
        return ApiResponse.ok(service.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('GROUP_CREATE')")
    public ApiResponse<UserGroupDTO> create(@Valid @RequestBody UserGroupRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('GROUP_UPDATE')")
    public ApiResponse<UserGroupDTO> update(@PathVariable Long id,
                                            @Valid @RequestBody UserGroupRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('GROUP_DELETE')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/members")
    @PreAuthorize("hasAuthority('GROUP_MANAGE_MEMBERS')")
    public ApiResponse<UserGroupDTO> addMember(@PathVariable Long id,
                                               @Valid @RequestBody AddMemberRequest req) {
        return ApiResponse.ok(service.addMember(id, req.userId()));
    }

    @DeleteMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAuthority('GROUP_MANAGE_MEMBERS')")
    public ApiResponse<UserGroupDTO> removeMember(@PathVariable Long id,
                                                  @PathVariable Long userId) {
        return ApiResponse.ok(service.removeMember(id, userId));
    }
}
