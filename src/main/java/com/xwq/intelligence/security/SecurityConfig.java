package com.xwq.intelligence.security;

import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.ObjectMapper;
import com.xwq.intelligence.common.ApiResponse;
import com.xwq.intelligence.common.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Spring Security 6 配置：无状态 + JWT + CORS。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private final JwtAuthFilter jwtAuthFilter;
    private final ObjectMapper objectMapper;

    /** 允许跨域的来源，逗号分隔。生产可设为空（同源通过 nginx 转发，不需要 CORS） */
    @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:4173}")
    private String allowedOrigins;

    /**
     * 额外固定放行的部署入口（逗号分隔），始终与 allowed-origins 合并。
     * 为什么单列一项：Docker 容器创建后环境变量改不了（NAS 上只能停/启容器，
     * 不能重建），.env 里残留的 APP_CORS_ALLOWED_ORIGINS（只含 dev 端口）会一直压过
     * application.yml，导致浏览器访问 http://192.168.31.215:8888 时被 CORS 过滤器
     * 以 403 Invalid CORS request 拒掉。换一个 env 覆盖不到的属性名，才能在只换 jar
     * 的前提下把部署入口补回来。设为空则不追加。
     */
    @Value("${app.cors.deploy-origins:}")
    private String deployOrigins;

    /**
     * 以下 4 项原先写死在代码里、yml 里那段同名配置是死配置（L1）。
     * 现在统一从 application.yml 读（均为逗号分隔字符串，与 @Value 绑定方式一致）。
     */
    @Value("${app.cors.allowed-methods:GET,POST,PUT,DELETE,PATCH,OPTIONS}")
    private String allowedMethods;

    @Value("${app.cors.allowed-headers:*}")
    private String allowedHeaders;

    @Value("${app.cors.exposed-headers:Authorization,X-Biz-Code}")
    private String exposedHeaders;

    @Value("${app.cors.allow-credentials:false}")
    private boolean allowCredentials;

    @Value("${app.cors.max-age:3600}")
    private long maxAge;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter, ObjectMapper objectMapper) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/register", "/api/auth/login",
                             "/api/auth/wx-login", "/api/auth/wx-bind",
                             "/api/auth/wx-register").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
            )
            .exceptionHandling(ex -> ex
                .accessDeniedHandler(jsonAccessDeniedHandler())
                .authenticationEntryPoint(jsonAuthenticationEntryPoint())
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * 自定义 403 处理器：把"权限不足"改成 ApiResponse 格式 + 打印拒绝详情。
     * 默认 handler 走 BasicErrorController，返回带 timestamp/error/path 的标准错误体，
     * 完全绕开 @RestControllerAdvice，前端拿不到业务码。
     */
    @Bean
    public AccessDeniedHandler jsonAccessDeniedHandler() {
        return (request, response, ex) -> {
            log.warn("ACCESS_DENIED: path={}, method={}, principal={}, required={}",
                request.getRequestURI(), request.getMethod(),
                request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "anonymous",
                ex.getMessage());
            writeJson(response, HttpServletResponse.SC_FORBIDDEN,
                ApiResponse.error(ErrorCode.FORBIDDEN, "权限不足: " + ex.getMessage()));
        };
    }

    /**
     * 自定义 401 处理器：未登录或 token 无效。同样换成 ApiResponse 格式。
     */
    @Bean
    public AuthenticationEntryPoint jsonAuthenticationEntryPoint() {
        return (request, response, ex) -> {
            log.warn("AUTH_REQUIRED: path={}, method={}, reason={}",
                request.getRequestURI(), request.getMethod(), ex.getMessage());
            writeJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                ApiResponse.error(ErrorCode.UNAUTHORIZED, "未登录或登录已过期"));
        };
    }

    private void writeJson(HttpServletResponse response, int status, Object body) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        // 把逗号分隔的字符串拆成列表，空字符串表示完全不允许跨域（生产同源场景）
        // 再并上 deploy-origins（部署入口，见字段注释），用 LinkedHashSet 去重保序
        Set<String> merged = new LinkedHashSet<>(allowedOrigins == null || allowedOrigins.isBlank()
            ? List.of()
            : List.of(allowedOrigins.split("\\s*,\\s*")));
        if (deployOrigins != null && !deployOrigins.isBlank()) {
            merged.addAll(List.of(deployOrigins.split("\\s*,\\s*")));
        }
        cfg.setAllowedOrigins(new ArrayList<>(merged));
        cfg.setAllowedMethods(splitCsv(allowedMethods, List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")));
        cfg.setAllowedHeaders(splitCsv(allowedHeaders, List.of("*")));
        cfg.setExposedHeaders(splitCsv(exposedHeaders, List.of("Authorization", "X-Biz-Code")));
        cfg.setAllowCredentials(allowCredentials);
        cfg.setMaxAge(maxAge);
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }

    /** 逗号分隔字符串 → 列表；空值回退默认值（避免 yml 留空导致配置全部失效）。 */
    private static List<String> splitCsv(String raw, List<String> fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return List.of(raw.split("\\s*,\\s*"));
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration cfg) throws Exception {
        return cfg.getAuthenticationManager();
    }
}
