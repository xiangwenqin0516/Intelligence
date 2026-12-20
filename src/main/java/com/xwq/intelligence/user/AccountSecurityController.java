package com.xwq.intelligence.user;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.user.dto.WxBindCurrentRequest;
import com.xwq.intelligence.user.dto.WxBindingDTO;
import com.xwq.intelligence.user.dto.WxUnbindRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账号安全接口（已登录态）。
 *
 * <ul>
 *   <li>GET  /api/account/wx-binding  查询微信绑定状态（不回显 openid）</li>
 *   <li>POST /api/account/wx-bind     把当前微信绑到当前账号（需当前密码 + wx.login code）</li>
 *   <li>POST /api/account/wx-unbind   解绑微信（需当前密码）</li>
 * </ul>
 *
 * <p>绑定必须在小程序里做：Web 端没有 {@code wx.login()}，拿不到 code。
 * Web 端只提供查看与解绑。</p>
 */
@RestController
@RequestMapping("/api/account")
public class AccountSecurityController {

    /** 客户端自报来源的请求头，缺省按 UNKNOWN 处理 */
    private static final String SOURCE_HEADER = "X-Client-Source";

    private final WxAuthService wxAuthService;

    public AccountSecurityController(WxAuthService wxAuthService) {
        this.wxAuthService = wxAuthService;
    }

    @GetMapping("/wx-binding")
    public ApiResponse<WxBindingDTO> binding(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(wxAuthService.getBinding(principal.getId()));
    }

    @PostMapping("/wx-bind")
    public ApiResponse<WxBindingDTO> bind(@Valid @RequestBody WxBindCurrentRequest req,
                                          @AuthenticationPrincipal UserPrincipal principal,
                                          HttpServletRequest http) {
        return ApiResponse.ok(wxAuthService.bindCurrentUser(
                principal.getId(), req.code(), req.password(), contextOf(http)));
    }

    @PostMapping("/wx-unbind")
    public ApiResponse<WxBindingDTO> unbind(@Valid @RequestBody WxUnbindRequest req,
                                            @AuthenticationPrincipal UserPrincipal principal,
                                            HttpServletRequest http) {
        return ApiResponse.ok(wxAuthService.unbindCurrentUser(
                principal.getId(), req.password(), contextOf(http)));
    }

    // ==================== 内部 ====================

    private static WxRequestContext contextOf(HttpServletRequest http) {
        String source = http.getHeader(SOURCE_HEADER);
        if (source == null || source.isBlank()) {
            source = WxBindLog.SOURCE_UNKNOWN;
        }
        String ip = http.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank()) {
            // X-Forwarded-For 可能是 "client, proxy1, proxy2"，取第一段
            ip = ip.split(",")[0].trim();
        } else {
            ip = http.getRemoteAddr();
        }
        return new WxRequestContext(source, ip, http.getHeader("User-Agent"));
    }
}
