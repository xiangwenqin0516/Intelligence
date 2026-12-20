package com.xwq.intelligence.security;

import com.xwq.intelligence.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Date;
import java.util.Set;

/**
 * JWT 工具：签发与解析。
 * <p>使用 HS256，密钥从 application.yml 注入（必须 ≥ 32 字节）。</p>
 *
 * <h3>弱密钥防护</h3>
 * <p>{@code application.yml} 里的默认值是公开写在源码仓库里的，任何人拿到仓库就能伪造
 * 任意用户的 token（含 ADMIN）。一旦后端通过内网穿透暴露到公网，这等于把保管箱敞开。
 * 因此命中弱密钥（或为空）时：</p>
 * <ol>
 *   <li>prod：改用本次启动随机生成的密钥并打 ERROR 日志——弱密钥立刻失效，
 *       服务不中断，代价是每次重启后旧 token 失效（用户重新登录即可）；</li>
 *   <li>dev：保持原行为，只打 WARN 日志。</li>
 * </ol>
 * <p>根治办法是把强密钥通过环境变量 {@code JWT_SECRET} 注入并重建容器。</p>
 */
@Component
public class JwtUtil {

    /** 公开写在仓库里的默认密钥，出现即视为未配置。 */
    private static final Set<String> WEAK_SECRETS = Set.of(
        "dev-secret-please-change-me-to-a-strong-random-string-32bytes-min");

    private final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration-ms}")
    private long expirationMs;

    @Value("${spring.profiles.active:prod}")
    private String[] activeProfiles;

    private SecretKey key;

    @PostConstruct
    public void init() {
        byte[] keyBytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        boolean weak = keyBytes.length < 32 || WEAK_SECRETS.contains(secret);
        if (weak) {
            boolean dev = java.util.Arrays.asList(activeProfiles).contains("dev");
            if (!dev) {
                // 弱密钥已被公开，不能再用来签发 token：换成本次启动随机生成的密钥。
                // 服务照常可用，但每次重启后旧 token 失效。
                log.error("=========================================================");
                log.error("[JwtUtil] app.jwt.secret is missing or uses a publicly known default value.");
                log.error("[JwtUtil] Falling back to a random per-start secret: previously issued tokens");
                log.error("[JwtUtil] are now INVALID, and the weak secret can no longer be used to forge");
                log.error("[JwtUtil] tokens. Inject a strong JWT_SECRET env var and recreate the container");
                log.error("[JwtUtil] to make the secret stable across restarts.");
                log.error("=========================================================");
                this.key = randomKey();
                return;
            }
            log.warn("[JwtUtil] DEV MODE: app.jwt.secret is weak/default - "
                + "tokens will be invalidated on every restart. Never do this in production.");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
    }

    /** 随机 32 字节密钥（仅在弱密钥兜底时使用）。 */
    private static SecretKey randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Keys.hmacShaKeyFor(bytes);
    }

    public String generateToken(User user) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
            .subject(String.valueOf(user.getId()))
            .claim("username", user.getUsername())
            .claim("role", user.getRole().name())
            .claim("enabled", user.getStatus() != null && user.getStatus() == 1)
            // M3: 令牌版本号；改密后 users.token_version 自增，旧 token 在 JwtAuthFilter 被拒
            .claim("ver", User.versionOf(user.getTokenVersion()))
            .issuedAt(now)
            .expiration(expiry)
            .signWith(key)
            .compact();
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
            .verifyWith(key)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }

    public Long getUserId(String token) {
        try {
            return Long.parseLong(parseClaims(token).getSubject());
        } catch (JwtException | NumberFormatException e) {
            return null;
        }
    }

    /**
     * 取令牌版本号（M3）。老 token 没有 {@code ver} 声明时返回 0；
     * 解析失败返回 null（调用方应先判 userId，正常情况下不会走到这里）。
     */
    public Integer getTokenVersion(String token) {
        try {
            Claims claims = parseClaims(token);
            Integer ver = claims.get("ver", Integer.class);
            return ver == null ? 0 : ver;
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
