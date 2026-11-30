package com.xwq.intelligence.user;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.user.dto.ChangePasswordRequest;
import com.xwq.intelligence.user.dto.LoginRequest;
import com.xwq.intelligence.user.dto.RegisterRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import com.xwq.intelligence.user.dto.WxBindRequest;
import com.xwq.intelligence.user.dto.WxLoginRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证相关接口。
 * <ul>
 *   <li>POST /api/auth/register  注册（首注册为 ADMIN）</li>
 *   <li>POST /api/auth/login     登录返回 JWT</li>
 *   <li>POST /api/auth/wx-login  微信小程序一键登录（code 换 openid）</li>
 *   <li>POST /api/auth/wx-bind   把微信绑定到已有账号</li>
 *   <li>GET  /api/auth/me        当前用户信息</li>
 *   <li>POST /api/auth/change-password  修改自己密码</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final WxAuthService wxAuthService;

    public AuthController(AuthService authService, WxAuthService wxAuthService) {
        this.authService = authService;
        this.wxAuthService = wxAuthService;
    }

    @PostMapping("/register")
    public ApiResponse<AuthService.LoginResult> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(authService.register(req));
    }

    @PostMapping("/login")
    public ApiResponse<AuthService.LoginResult> login(@Valid @RequestBody LoginRequest req) {
        return ApiResponse.ok(authService.login(req));
    }

    @GetMapping("/me")
    public ApiResponse<UserDTO> me(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(authService.me(principal.getId()));
    }

    /**
     * 微信小程序一键登录。
     * <p>code 由小程序 wx.login() 获取。已绑定微信的账号直接登录，
     * 未绑定的会自动创建一个微信账号（系统内首个用户仍是 ADMIN）。</p>
     */
    @PostMapping("/wx-login")
    public ApiResponse<AuthService.LoginResult> wxLogin(@Valid @RequestBody WxLoginRequest req) {
        return ApiResponse.ok(wxAuthService.wxLogin(req.code()));
    }

    /**
     * 把微信绑定到已有的用户名密码账号。
     * <p>用于「Web 端已有账号 + 小程序想用同一个保管箱」的场景。</p>
     */
    @PostMapping("/wx-bind")
    public ApiResponse<AuthService.LoginResult> wxBind(@Valid @RequestBody WxBindRequest req) {
        return ApiResponse.ok(wxAuthService.wxBind(req.code(), req.username(), req.password()));
    }

    @PostMapping("/change-password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        authService.changePassword(principal.getId(), req);
        return ApiResponse.ok();
    }
}
