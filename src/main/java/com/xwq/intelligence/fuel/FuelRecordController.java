package com.xwq.intelligence.fuel;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.fuel.dto.FuelRecordRequest;
import com.xwq.intelligence.fuel.dto.FuelRecordResponse;
import com.xwq.intelligence.fuel.dto.FuelStatsResponse;
import com.xwq.intelligence.fuel.dto.ImportFuelCsvResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

/**
 * 加油/充电记录 + 统计。
 * <ul>
 *   <li>GET    /api/vehicles/{vehicleId}/fuel-records  列出某车所有记录</li>
 *   <li>POST   /api/vehicles/{vehicleId}/fuel-records  新增</li>
 *   <li>POST   /api/vehicles/{vehicleId}/fuel-records/import-csv  从小熊油耗 CSV 批量导入</li>
 *   <li>PUT    /api/fuel-records/{id}                 修改</li>
 *   <li>DELETE /api/fuel-records/{id}                 删除</li>
 *   <li>GET    /api/vehicles/{vehicleId}/stats?from=&to=  统计</li>
 * </ul>
 */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class FuelRecordController {

    private final FuelRecordService recordService;
    private final FuelStatsService statsService;

    @GetMapping("/api/vehicles/{vehicleId}/fuel-records")
    public ApiResponse<List<FuelRecordResponse>> list(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId) {
        return ApiResponse.ok(recordService.listByVehicle(me.getId(), vehicleId));
    }

    @PostMapping("/api/vehicles/{vehicleId}/fuel-records")
    public ApiResponse<FuelRecordResponse> create(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @Valid @RequestBody FuelRecordRequest request) {
        return ApiResponse.ok(recordService.create(me.getId(), vehicleId, request));
    }

    /**
     * 从小熊油耗 CSV 文件批量导入。multipart/form-data，字段名 file。
     */
    @PostMapping(value = "/api/vehicles/{vehicleId}/fuel-records/import-csv",
                 consumes = "multipart/form-data")
    public ApiResponse<ImportFuelCsvResponse> importCsv(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @RequestPart("file") MultipartFile file) {
        return ApiResponse.ok(recordService.importFromCsv(me.getId(), vehicleId, file));
    }

    @PutMapping("/api/fuel-records/{id}")
    public ApiResponse<FuelRecordResponse> update(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id,
            @Valid @RequestBody FuelRecordRequest request) {
        return ApiResponse.ok(recordService.update(me.getId(), id, request));
    }

    @DeleteMapping("/api/fuel-records/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long id) {
        recordService.delete(me.getId(), id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/api/vehicles/{vehicleId}/stats")
    public ApiResponse<FuelStatsResponse> stats(
            @AuthenticationPrincipal UserPrincipal me,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(statsService.stats(me.getId(), vehicleId, from, to));
    }
}
