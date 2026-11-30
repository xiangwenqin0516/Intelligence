package com.xwq.intelligence.fuel;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.fuel.dto.VehicleRequest;
import com.xwq.intelligence.fuel.dto.VehicleResponse;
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
 * 车辆管理。
 * <ul>
 *   <li>GET    /api/vehicles               我的车辆</li>
 *   <li>POST   /api/vehicles               新建</li>
 *   <li>GET    /api/vehicles/{id}          单车详情</li>
 *   <li>PUT    /api/vehicles/{id}          修改</li>
 *   <li>DELETE /api/vehicles/{id}          删除（级联删记录）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/vehicles")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class VehicleController {

    private final VehicleService vehicleService;

    @GetMapping
    public ApiResponse<List<VehicleResponse>> list(@AuthenticationPrincipal UserPrincipal me) {
        return ApiResponse.ok(vehicleService.list(me.getId()));
    }

    @PostMapping
    public ApiResponse<VehicleResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody VehicleRequest request) {
        return ApiResponse.ok(vehicleService.create(me.getId(), request));
    }

    @GetMapping("/{id}")
    public ApiResponse<VehicleResponse> get(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        return ApiResponse.ok(vehicleService.get(me.getId(), id));
    }

    @PutMapping("/{id}")
    public ApiResponse<VehicleResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody VehicleRequest request) {
        return ApiResponse.ok(vehicleService.update(me.getId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        vehicleService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }
}
