package com.xwq.intelligence.user;

import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.security.ClientIpResolver;
import com.xwq.intelligence.security.UserPrincipal;
import com.xwq.intelligence.user.dto.ChangePasswordRequest;
import com.xwq.intelligence.user.dto.LoginRequest;
import com.xwq.intelligence.user.dto.RegisterRequest;
import com.xwq.intelligence.user.dto.UpdateProfileRequest;
import com.xwq.intelligence.user.dto.UserDTO;
import com.xwq.intelligence.user.dto.WxBindRequest;
import com.xwq.intelligence.user.dto.WxLoginRequest;
import com.xwq.intelligence.user.dto.WxRegisterRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证相关接口。
 * <ul>
 *   <li>POST /api/auth/register     注册（首注册为 ADMIN）</li>
 *   <li>POST /api/auth/login        登录返回 JWT</li>
 *   <li>POST /api/auth/wx-login     微信一键登录（code 换 openid，未绑定则自动注册）</li>
 *   <li>POST /api/auth/wx-bind      把微信绑定到已有账号（验用户名密码）</li>
 *   <li>POST /api/auth/wx-register  用微信注册新账号并绑定</li>
 *   <li>GET  /api/auth/me           当前用户信息</li>
 *   <li>PUT  /api/auth/profile      修改自己的昵称与用户名</li>
 *   <li>POST /api/auth/change-password  修改自己密码</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** 客户端自报来源的请求头，仅用于绑定审计 */
    private static final String SOURCE_HEADER = "X-Client-Source";

    private final AuthService authService;
    private final WxAuthService wxAuthService;
    private final UserService userService;

    public AuthController(AuthService authService, WxAuthService wxAuthService, UserService userService) {
        this.authService = authService;
        this.wxAuthService = wxAuthService;
        this.userService = userService;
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
     * 修改自己的昵称与用户名。
     *
     * <p>规则与管理员在「用户管理」里改别人时完全一致：</p>
     * <ul>
     *   <li>用户名<b>全局唯一</b>：撞名返回 {@code 1002 用户名已被占用}；</li>
     *   <li>用户名<b>30 天内只允许改一次</b>：冷却期内返回 {@code 1011}，
     *       并在 message 里给出下次可修改时间；</li>
     *   <li>昵称（displayName）不限次数。</li>
     * </ul>
     *
     * <p>角色与启用状态不在入参里——普通用户改不了自己的权限。</p>
     */
    @PutMapping("/profile")
    public ApiResponse<UserDTO> updateProfile(@AuthenticationPrincipal UserPrincipal principal,
                                               @Valid @RequestBody UpdateProfileRequest req) {
        return ApiResponse.ok(userService.updateOwnProfile(principal.getId(), req));
    }

    /**
     * 微信小程序一键登录。
     *
     * <p>code 由小程序 wx.login() 获取（5 分钟有效、只能用一次）。
     * 已绑定微信的账号直接登录；<b>未绑定则自动注册一个新账号并绑定该 openid</b>
     * （v3：微信登录自动注册），直接签发 JWT。</p>
     */
    @PostMapping("/wx-login")
    public ApiResponse<AuthService.LoginResult> wxLogin(@Valid @RequestBody WxLoginRequest req) {
        return ApiResponse.ok(wxAuthService.wxLogin(req.code()));
    }

    /**
     * 未登录态：把微信绑定到已有的用户名密码账号。
     *
     * <p>用于「Web 端已有账号 + 小程序想用同一个保管箱」的场景。
     * 已登录态下的绑定走 {@code POST /api/account/wx-bind}。</p>
     */
    @PostMapping("/wx-bind")
    public ApiResponse<AuthService.LoginResult> wxBind(@Valid @RequestBody WxBindRequest req,
                                                       HttpServletRequest http) {
        return ApiResponse.ok(wxAuthService.wxBind(req.code(), req.username(), req.password(),
                contextOf(http)));
    }

    /**
     * 未登录态：用微信注册新账号并绑定。
     *
     * <p>用户名密码规则与 {@code /api/auth/register} 一致，账号创建后立刻绑定当前 openid。</p>
     */
    @PostMapping("/wx-register")
    public ApiResponse<AuthService.LoginResult> wxRegister(@Valid @RequestBody WxRegisterRequest req,
                                                           HttpServletRequest http) {
        return ApiResponse.ok(wxAuthService.wxRegister(req.code(), req.username(), req.password(),
                req.displayName(), contextOf(http)));
    }

    @PostMapping("/change-password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        authService.changePassword(principal.getId(), req);
        return ApiResponse.ok();
    }

    private static WxRequestContext contextOf(HttpServletRequest http) {
        String source = http.getHeader(SOURCE_HEADER);
        if (source == null || source.isBlank()) {
            source = WxBindLog.SOURCE_UNKNOWN;
        }
        // L2: 取 X-Forwarded-For 末段（nginx 追加的真实对端），不信任客户端自报的首段
        String ip = ClientIpResolver.resolve(http);
        return new WxRequestContext(source, ip, http.getHeader("User-Agent"));
    }
}
