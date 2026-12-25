package com.xwq.intelligence.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.security.JwtUtil;
import com.xwq.intelligence.user.dto.UserDTO;
import com.xwq.intelligence.user.dto.WxBindingDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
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
 * 微信小程序登录与账号绑定服务。
 *
 * <h3>绑定模型（v2）</h3>
 * <p>一个微信号（openid）最多绑一个账号，一个账号最多绑一个微信号。两种入口：</p>
 * <ol>
 *   <li><b>未登录态</b>：{@link #wxLogin} / {@link #wxBind} / {@link #wxRegister}</li>
 *   <li><b>已登录态</b>：{@link #bindCurrentUser} / {@link #unbindCurrentUser} / {@link #getBinding}</li>
 * </ol>
 *
 * <h3>与 v1 的行为差异（重要）</h3>
 * <p>v1 在 openid 未绑定时会<b>自动创建一个 {@code wx_xxxxxx} 影子账号</b>，密码是随机 UUID。
 * 这让「微信登录后绑定自己的账号」变成死路：openid 已被影子账号占住，
 * 用户想绑自己账号时 {@code wxBind} 会命中 {@code WX_ALREADY_BOUND} 直接拒绝；
 * 而影子账号的随机密码没人知道，解绑即锁死，也无法在 Web 端登录。</p>
 * <p>v2 改为：<b>未绑定就返回 {@link ErrorCode#WX_NOT_BOUND}</b>，由前端引导用户
 * 「绑定已有账号」或「注册新账号」。因此系统里不会再产生影子账号。</p>
 * <p>v3（当前）：按用户要求重新支持「<b>微信登录自动注册</b>」——openid 未绑定时
 * {@link #wxLogin} 自动创建账号并绑定（用户名 {@code wx_ + openid 前 12 位}），
 * 直接签发 JWT。历史遗留的 {@code wx_xxx} 影子账号（用户 11 / 12）已禁用并解绑。</p>
 *
 * <h3>安全约束</h3>
 * <ul>
 *   <li>绑定 / 解绑都要验当前密码：绑定成功等于授予该微信号免密登录权，
 *       只凭 JWT 就能绑的话，token 泄露即等于账号被长期接管。</li>
 *   <li>限流用独立的 {@link WxBindRateLimiter}，<b>不复用</b>登录的
 *       {@code failedAttempts} / {@code lockedUntil}，否则攻击者可以通过绑定接口
 *       把正常用户锁在门外。</li>
 *   <li>openid / unionid 永不回显前端（见 {@link WxBindingDTO}）。</li>
 *   <li>每次绑定 / 解绑 / 注册都写 {@code wx_bind_logs} 审计表。</li>
 * </ul>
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
    private final WxBindRateLimiter rateLimiter;
    private final WxBindAuditService auditService;

    @Value("${app.wx.app-id:}")
    private String appId;

    @Value("${app.wx.app-secret:}")
    private String appSecret;

    public WxAuthService(UserRepository userRepository,
                         PasswordEncoder passwordEncoder,
                         JwtUtil jwtUtil,
                         WxBindRateLimiter rateLimiter,
                         WxBindAuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.rateLimiter = rateLimiter;
        this.auditService = auditService;
    }

    // ==================== 未登录态 ====================

    /**
     * 微信一键登录。
     *
     * <p>openid 已绑定账号 → 直接签发 JWT；<b>未绑定 → 自动注册一个新账号并绑定该 openid</b>
     * （v3：支持微信登录自动注册，不必再先填用户名密码）。</p>
     */
    @Transactional
    public AuthService.LoginResult wxLogin(String code) {
        WxSession session = resolveSession(code);

        Optional<User> bound = userRepository.findByWxOpenid(session.openid());
        if (bound.isEmpty()) {
            return autoRegister(session);
        }

        User user = bound.get();
        // 开放平台绑定后 unionid 才会出现：趁登录顺手回填，绑定前后都不需要改代码
        if (session.unionid() != null && !session.unionid().isBlank()
                && (user.getWxUnionid() == null || user.getWxUnionid().isBlank())) {
            user.setWxUnionid(session.unionid());
            log.info("WX_UNIONID_BACKFILL: userId={}", user.getId());
        }

        log.info("WX_LOGIN: userId={}, username={}, role={}",
                user.getId(), user.getUsername(), user.getRole());
        return issueToken(user);
    }

    /**
     * 微信登录时该 openid 还没有账号 → 自动注册并绑定（v3）。
     *
     * <p>用户名取 {@code wx_ + openid 前 12 位}（与历史自动建号格式一致），
     * 撞名时追加序号；密码写一段随机 UUID 的 BCrypt 哈希——没人知道它，
     * 这个账号只能用微信登录（后续可在「账号安全」里用微信身份改密）。</p>
     *
     * <p>并发时（同一 openid 两次登录同时建号）由 {@code uk_users_wx_openid}
     * 唯一索引兜底，捕获冲突后重查一次直接登录。</p>
     */
    private AuthService.LoginResult autoRegister(WxSession session) {
        String base = "wx_" + shortOpenid(session.openid());
        String username = base;
        int seq = 0;
        while (userRepository.existsByUsername(username)) {
            seq++;
            if (seq > 50) {
                username = base + "_" + Long.toHexString(System.nanoTime());
                break;
            }
            username = base + "_" + seq;
        }

        boolean isFirstUser = userRepository.count() == 0;
        User user = User.builder()
                .username(username)
                .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString()))
                .displayName("微信用户")
                .role(isFirstUser ? Role.ADMIN : Role.USER)
                .status(1)
                .failedAttempts(0)
                .wxOpenid(session.openid())
                .wxUnionid(blankToNull(session.unionid()))
                .wxBoundAt(Instant.now())
                .tokenVersion(0)
                .build();
        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // 并发建号：openid 唯一索引冲突 → 重查后直接登录
            Optional<User> again = userRepository.findByWxOpenid(session.openid());
            if (again.isPresent()) {
                return issueToken(again.get());
            }
            log.warn("WX_AUTO_REGISTER_CONFLICT: username={}, reason={}",
                    username, e.getMostSpecificCause().getMessage());
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND, "注册冲突，请重试");
        }

        auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_REGISTER,
                WxBindLog.RESULT_SUCCESS, "auto register on wx-login", WxRequestContext.unknown());
        log.info("WX_AUTO_REGISTER: userId={}, username={}, role={}, isFirstUser={}",
                user.getId(), user.getUsername(), user.getRole(), isFirstUser);

        return issueToken(user);
    }

    /** openid 前 12 位作为用户名后缀（只保留 [A-Za-z0-9_]） */
    private static String shortOpenid(String openid) {
        if (openid == null || openid.isBlank()) {
            return "user";
        }
        String s = openid.length() <= 12 ? openid : openid.substring(0, 12);
        String cleaned = s.replaceAll("[^A-Za-z0-9_]", "");
        return cleaned.isEmpty() ? "user" : cleaned;
    }

    /**
     * 未登录态：把当前微信绑定到一个已有的用户名密码账号上，绑定后直接登录。
     *
     * <p>与 {@link #bindCurrentUser} 的区别是这里用「用户名 + 密码」自证身份，
     * 用于小程序里「我有账号，直接绑」的场景。</p>
     */
    @Transactional
    public AuthService.LoginResult wxBind(String code, String username, String password) {
        return wxBind(code, username, password, WxRequestContext.unknown());
    }

    @Transactional
    public AuthService.LoginResult wxBind(String code, String username, String password,
                                          WxRequestContext ctx) {
        String name = username == null ? "" : username.trim();
        String limiterKey = "name:" + name.toLowerCase();
        rateLimiter.check(limiterKey);

        WxSession session = resolveSession(code);

        User user = userRepository.findByUsername(name).orElse(null);
        if (user == null) {
            // 不区分「用户不存在」与「密码错」，防账号枚举
            rateLimiter.recordFailure(limiterKey);
            auditService.record(null, session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "user not found", ctx);
            throw invalidCredentials();
        }
        // H1: 与密码登录一致，被锁定的账号不得通过「绑定微信」绕过锁定
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "account locked", ctx);
            throw new BusinessException(ErrorCode.ACCOUNT_LOCKED, "Account is locked, try again later");
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            rateLimiter.recordFailure(limiterKey);
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "bad password", ctx);
            throw invalidCredentials();
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "account disabled", ctx);
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account is disabled");
        }

        // 该微信已绑定到别的账号 -> 拒绝，避免一个微信抢走别人的账号
        Optional<User> existing = userRepository.findByWxOpenid(session.openid());
        if (existing.isPresent() && !existing.get().getId().equals(user.getId())) {
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "openid bound to another user", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "该微信已绑定到另一个账号，请直接用它登录");
        }
        // 目标账号已绑了别的微信 -> 必须先解绑
        if (hasText(user.getWxOpenid()) && !user.getWxOpenid().equals(session.openid())) {
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "account already bound to another openid", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND_SELF,
                    "该账号已绑定另一个微信号，请先解绑");
        }

        applyBinding(user, session);
        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // 并发下两个请求同时绑同一个 openid：唯一索引兜底
            log.warn("WX_BIND_CONFLICT: userId={}, reason={}", user.getId(), e.getMostSpecificCause().getMessage());
            auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "unique index conflict", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "该微信已绑定到另一个账号，请直接用它登录");
        }

        rateLimiter.reset(limiterKey);
        auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_BIND,
                WxBindLog.RESULT_SUCCESS, null, ctx);
        log.info("WX_BIND: userId={}, username={}", user.getId(), user.getUsername());

        return issueToken(user);
    }

    /**
     * 未登录态：用微信身份注册一个新账号并绑定。
     *
     * <p>用户名密码规则与 {@code POST /api/auth/register} 一致；
     * 区别是账号一出生就绑好了 openid。</p>
     */
    @Transactional
    public AuthService.LoginResult wxRegister(String code, String username, String password,
                                              String displayName, WxRequestContext ctx) {
        String name = username == null ? "" : username.trim();
        String limiterKey = "reg:" + name.toLowerCase();
        rateLimiter.check(limiterKey);

        WxSession session = resolveSession(code);

        // 该微信已经绑过账号 -> 不允许再注册一个，直接引导登录
        if (userRepository.findByWxOpenid(session.openid()).isPresent()) {
            auditService.record(null, session.openid(), WxBindLog.ACTION_REGISTER,
                    WxBindLog.RESULT_FAIL, "openid already bound", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "该微信已绑定账号，请直接登录");
        }
        if (userRepository.existsByUsername(name)) {
            auditService.record(null, session.openid(), WxBindLog.ACTION_REGISTER,
                    WxBindLog.RESULT_FAIL, "username taken", ctx);
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS, "用户名已被占用");
        }

        boolean isFirstUser = userRepository.count() == 0;
        User user = User.builder()
                .username(name)
                .passwordHash(passwordEncoder.encode(password))
                .displayName(hasText(displayName) ? displayName.trim() : name)
                .role(isFirstUser ? Role.ADMIN : Role.USER)
                .status(1)
                .failedAttempts(0)
                .wxOpenid(session.openid())
                .wxUnionid(blankToNull(session.unionid()))
                .wxBoundAt(Instant.now())
                .build();
        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // 用户名唯一索引 / openid 唯一索引兜底（并发注册）
            log.warn("WX_REGISTER_CONFLICT: username={}, reason={}", name,
                    e.getMostSpecificCause().getMessage());
            auditService.record(null, session.openid(), WxBindLog.ACTION_REGISTER,
                    WxBindLog.RESULT_FAIL, "unique index conflict", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "该微信或用户名已被占用，请直接登录");
        }

        rateLimiter.reset(limiterKey);
        auditService.record(user.getId(), session.openid(), WxBindLog.ACTION_REGISTER,
                WxBindLog.RESULT_SUCCESS, null, ctx);
        log.info("WX_REGISTER: userId={}, username={}, role={}, isFirstUser={}",
                user.getId(), user.getUsername(), user.getRole(), isFirstUser);

        return issueToken(user);
    }

    // ==================== 已登录态 ====================

    /** 查询当前账号的微信绑定状态（不含 openid） */
    @Transactional(readOnly = true)
    public WxBindingDTO getBinding(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));
        return toBindingDTO(user);
    }

    /**
     * 已登录态：把当前微信绑定到当前账号。
     *
     * <p>先验密码再换 openid：密码错误时不会白白消耗掉 code
     * （code 只能用一次、5 分钟有效）。</p>
     */
    @Transactional
    public WxBindingDTO bindCurrentUser(Long userId, String code, String password, WxRequestContext ctx) {
        String limiterKey = "user:" + userId;
        rateLimiter.check(limiterKey);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            rateLimiter.recordFailure(limiterKey);
            auditService.record(userId, user.getWxOpenid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "bad password", ctx);
            throw new BusinessException(ErrorCode.OLD_PASSWORD_MISMATCH, "当前密码不正确");
        }

        WxSession session = resolveSession(code);

        if (hasText(user.getWxOpenid()) && !user.getWxOpenid().equals(session.openid())) {
            auditService.record(userId, session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "account already bound to another openid", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND_SELF,
                    "当前账号已绑定另一个微信号，请先解绑");
        }
        Optional<User> existing = userRepository.findByWxOpenid(session.openid());
        if (existing.isPresent() && !existing.get().getId().equals(userId)) {
            auditService.record(userId, session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "openid bound to another user", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND,
                    "该微信已绑定到另一个账号");
        }

        applyBinding(user, session);
        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            log.warn("WX_BIND_CONFLICT: userId={}, reason={}", userId,
                    e.getMostSpecificCause().getMessage());
            auditService.record(userId, session.openid(), WxBindLog.ACTION_BIND,
                    WxBindLog.RESULT_FAIL, "unique index conflict", ctx);
            throw new BusinessException(ErrorCode.WX_ALREADY_BOUND, "该微信已绑定到另一个账号");
        }

        rateLimiter.reset(limiterKey);
        auditService.record(userId, session.openid(), WxBindLog.ACTION_BIND,
                WxBindLog.RESULT_SUCCESS, null, ctx);
        log.info("WX_BIND_CURRENT: userId={}, username={}", user.getId(), user.getUsername());
        return toBindingDTO(user);
    }

    /** 已登录态：解绑当前账号的微信。必须验当前密码。 */
    @Transactional
    public WxBindingDTO unbindCurrentUser(Long userId, String password, WxRequestContext ctx) {
        String limiterKey = "user:" + userId;
        rateLimiter.check(limiterKey);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found"));

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            rateLimiter.recordFailure(limiterKey);
            auditService.record(userId, user.getWxOpenid(), WxBindLog.ACTION_UNBIND,
                    WxBindLog.RESULT_FAIL, "bad password", ctx);
            throw new BusinessException(ErrorCode.OLD_PASSWORD_MISMATCH, "当前密码不正确");
        }
        if (!hasText(user.getWxOpenid())) {
            throw new BusinessException(ErrorCode.WX_NOT_BOUND, "当前账号未绑定微信");
        }
        if (!hasUsablePassword(user)) {
            auditService.record(userId, user.getWxOpenid(), WxBindLog.ACTION_UNBIND,
                    WxBindLog.RESULT_FAIL, "no usable password", ctx);
            throw new BusinessException(ErrorCode.WX_UNBIND_NOT_ALLOWED,
                    "当前账号没有可用的登录密码，解绑后将无法登录，请先设置密码");
        }

        String openid = user.getWxOpenid();
        user.setWxOpenid(null);
        user.setWxUnionid(null);
        user.setWxBoundAt(null);
        user = userRepository.save(user);

        rateLimiter.reset(limiterKey);
        auditService.record(userId, openid, WxBindLog.ACTION_UNBIND,
                WxBindLog.RESULT_SUCCESS, null, ctx);
        log.info("WX_UNBIND: userId={}, username={}", user.getId(), user.getUsername());
        return toBindingDTO(user);
    }

    // ==================== 内部实现 ====================

    private void applyBinding(User user, WxSession session) {
        user.setWxOpenid(session.openid());
        if (hasText(session.unionid())) {
            user.setWxUnionid(session.unionid());
        }
        user.setWxBoundAt(Instant.now());
    }

    private WxBindingDTO toBindingDTO(User user) {
        boolean bound = hasText(user.getWxOpenid());
        return new WxBindingDTO(bound, bound ? user.getWxBoundAt() : null,
                bound && hasUsablePassword(user));
    }

    /** 账号是否还有可用的登录密码（解绑后必须还能用密码登录） */
    private static boolean hasUsablePassword(User user) {
        return hasText(user.getPasswordHash());
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String blankToNull(String s) {
        return hasText(s) ? s : null;
    }

    /** 日志里只打 openid 前 8 位，避免日志泄露免密登录凭据 */
    private static String head(String openid) {
        if (openid == null) {
            return null;
        }
        return openid.length() <= 8 ? openid : openid.substring(0, 8);
    }

    private AuthService.LoginResult issueToken(User user) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account is disabled");
        }
        // H1: 微信登录路径同样遵守账号锁定，否则密码登录被锁后可用微信免密绕过
        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new BusinessException(ErrorCode.ACCOUNT_LOCKED, "Account is locked, try again later");
        }
        // 与密码登录一致：定向 SQL 更新登录信息，不整行 save 覆盖并发失败计数（H11）
        userRepository.markLoginSuccess(user.getId(), now);
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        return new AuthService.LoginResult(jwtUtil.generateToken(user), UserDTO.from(user));
    }

    private static BusinessException invalidCredentials() {
        return new BusinessException(ErrorCode.INVALID_CREDENTIALS,
                "Invalid username or password");
    }

    /** 用 code 调微信 jscode2session 换 openid（+ 绑定开放平台时才有 unionid） */
    private WxSession resolveSession(String code) {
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

        // unionid 只有小程序绑定了微信开放平台才会返回；当前未绑定，这里长期为 null。
        // 字段先留着，绑定开放平台后无需改代码。
        JsonNode unionidNode = node.get("unionid");
        String unionid = (unionidNode == null || unionidNode.isNull())
                ? null : blankToNull(unionidNode.asText());

        return new WxSession(openid, unionid);
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    /** jscode2session 的结果 */
    public record WxSession(String openid, String unionid) {}
}
