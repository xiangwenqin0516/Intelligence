package com.xwq.intelligence.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.security.JwtUtil;
import com.xwq.intelligence.user.dto.UserDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 微信小程序登录服务。
 *
 * <p>流程：</p>
 * <ol>
 *   <li>小程序调用 {@code wx.login()} 拿到 code</li>
 *   <li>后端用 code 调微信 {@code jscode2session} 换 openid</li>
 *   <li>openid 已绑定账号 -> 直接签发 JWT</li>
 *   <li>openid 未绑定 -> 自动创建一个微信账号（系统里第一个用户仍是 ADMIN）</li>
 * </ol>
 *
 * <p>如果用户已有 Web 端账号，可用 {@link #wxBind} 把微信绑定到那个账号上，
 * 这样小程序和 Web 端看到的是同一份保管箱数据。</p>
 *
 * <p>不依赖 Spring 的 HTTP 客户端，直接用 JDK 内置的 {@link HttpClient}，
 * 减少版本差异带来的风险。</p>
 */
@Service
public class WxAuthService {

    private static final Logger log = LoggerFactory.getLogger(WxAuthService.class);
    private static final String JSCODE2SESSION =
            "https://api.weixin.qq.com/sns/jscode2session";

    /**
     * Jackson 2 的 ObjectMapper。
     * <p>与本项目其它模块（LlmService / ExpenseService）保持一致：
     * Spring Boot 4 的 {@code spring-boot-starter-json} 注入的是 Jackson 3
     * （{@code tools.jackson}）的 bean，而 Jackson 2 这里只作为普通工具类使用，
     * 手动 new 出来，避免和 Jackson 3 的 bean 产生注入歧义。</p>
     */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Value("${app.wx.app-id:}")
    private String appId;

    @Value("${app.wx.app-secret:}")
    private String appSecret;

    public WxAuthService(UserRepository userRepository,
                         PasswordEncoder passwordEncoder,
                         JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    // ==================== 对外接口 ====================

    /** 微信一键登录：已绑定则登录，未绑定则自动建号 */
    @Transactional
    public AuthService.LoginResult wxLogin(String code) {
        String openid = resolveOpenid(code);

        Optional<User> bound = userRepository.findByWxOpenid(openid);
        if (bound.isPresent()) {
            User user = bound.get();
            log.info("WX_LOGIN: userId={}, username={}, role={}",
                    user.getId(), user.getUsername(), user.getRole());
            return issueToken(user);
        }

        // 首次登录：自动创建账号。系统里一个用户都没有时，该用户就是 ADMIN。
        boolean isFirstUser = userRepository.count() == 0;
        User user = User.builder()
                .username(generateUsername(openid))
                .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString()))
                .displayName("微信用户")
                .role(isFirstUser ? Role.ADMIN : Role.USER)
                .status(1)
                .failedAttempts(0)
                .wxOpenid(openid)
                .build();
        user = userRepository.save(user);

        log.info("WX_LOGIN_NEW: userId={}, username={}, role={}, isFirstUser={}",
                user.getId(), user.getUsername(), user.getRole(), isFirstUser);
        return new AuthService.LoginResult(jwtUtil.generateToken(user), UserDTO.from(user));
    }

    /** 把微信绑定到一个已有的用户名密码账号上（校验密码后绑定） */
    @Transactional
    public AuthService.LoginResult wxBind(String code, String username, String password) {
        String openid = resolveOpenid(code);

        User user = userRepository.findByUsername(username.trim())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_CREDENTIALS, "Invalid username or password"));

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(
                    ErrorCode.INVALID_CREDENTIALS, "Invalid username or password");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account is disabled");
        }

        // 该微信已绑定到别的账号 -> 拒绝，避免一个微信抢走别人的账号
        Optional<User> existing = userRepository.findByWxOpenid(openid);
        if (existing.isPresent() && !existing.get().getId().equals(user.getId())) {
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "This WeChat account is already bound to another user");
        }

        user.setWxOpenid(openid);
        user.setLastLoginAt(Instant.now());
        user = userRepository.save(user);

        log.info("WX_BIND: userId={}, username={}", user.getId(), user.getUsername());
        return new AuthService.LoginResult(jwtUtil.generateToken(user), UserDTO.from(user));
    }

    // ==================== 内部实现 ====================

    private AuthService.LoginResult issueToken(User user) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account is disabled");
        }
        user.setLastLoginAt(Instant.now());
        User saved = userRepository.save(user);
        return new AuthService.LoginResult(jwtUtil.generateToken(saved), UserDTO.from(saved));
    }

    /** 用 code 调微信 jscode2session 换 openid */
    private String resolveOpenid(String code) {
        if (appId == null || appId.isBlank() || appSecret == null || appSecret.isBlank()) {
            throw new BusinessException(ErrorCode.WX_NOT_CONFIGURED,
                    "app.wx.app-id / app.wx.app-secret not configured");
        }
        if (code == null || code.isBlank()) {
            throw new BusinessException(ErrorCode.WX_CODE_INVALID, "code is required");
        }

        String url = JSCODE2SESSION
                + "?appid=" + enc(appId)
                + "&secret=" + enc(appSecret)
                + "&js_code=" + enc(code)
                + "&grant_type=authorization_code";

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        HttpResponse<String> resp;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .GET()
                    .timeout(Duration.ofSeconds(10))
                    .build();
            resp = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            log.error("WX_API_IO_ERROR: {}", e.getMessage());
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "Failed to call WeChat API", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "Interrupted while calling WeChat API", e);
        }

        JsonNode node;
        try {
            node = MAPPER.readTree(resp.body());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "Invalid WeChat API response", e);
        }

        if (node.has("errcode") && node.get("errcode").asInt(0) != 0) {
            String errmsg = node.path("errmsg").asText("unknown error");
            log.warn("WX_API_ERROR: errcode={}, errmsg={}",
                    node.path("errcode").asInt(0), errmsg);
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "WeChat auth failed: " + errmsg);
        }

        JsonNode openidNode = node.get("openid");
        if (openidNode == null || openidNode.isNull()) {
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "WeChat API returned no openid");
        }
        String openid = openidNode.asText();
        if (openid.isBlank()) {
            throw new BusinessException(ErrorCode.WX_CODE_INVALID,
                    "WeChat API returned empty openid");
        }
        return openid;
    }

    /** 生成一个不冲突的用户名 */
    private String generateUsername(String openid) {
        String clean = openid.replaceAll("[^a-zA-Z0-9]", "");
        if (clean.isEmpty()) clean = Integer.toHexString(openid.hashCode());
        String base = "wx_" + clean.substring(0, Math.min(12, clean.length()));

        String candidate = base;
        int i = 1;
        while (userRepository.existsByUsername(candidate)) {
            candidate = base + "_" + i++;
        }
        return candidate;
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }
}
