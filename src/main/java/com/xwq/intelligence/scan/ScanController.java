package com.xwq.intelligence.scan;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.scan.dto.ScanParseRequest;
import com.xwq.intelligence.scan.dto.ScanParseResponse;
import com.xwq.intelligence.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 扫码解析接口（F6）—— 纯解析，不落库。
 * <ul>
 *   <li>POST /api/scan/parse  {content} → {type, title, parsed, suggestedAction}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/scan")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
public class ScanController {

    private final ScanParseService scanParseService;

    @PostMapping("/parse")
    public ApiResponse<ScanParseResponse> parse(
            @AuthenticationPrincipal UserPrincipal me,
            @Valid @RequestBody ScanParseRequest request) {
        return ApiResponse.ok(scanParseService.parse(request.content()));
    }
}
