package com.xwq.intelligence.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * JWT 认证过滤器:每个请求解析 Authorization 头,把 user 放进 SecurityContext。
 *
 * <p>解析失败处理:</p>
 * <ul>
 *   <li>未携带 token → 放行,由后续 Spring Security 过滤器根据 {@code .anyRequest().authenticated()} 决定 401。</li>
 *   <li>token 格式错误 / 签名错误 / 过期 → 修正前直接放行,本过滤器不再干预。
 *       修正 #21:改为显式写 401 + JSON 响应体,避免半授权状态。</li>
 *   <li>token 合法但用户被禁用 → 同样显式 403。</li>
 * </ul>
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";
    private static final String CONTENT_TYPE_JSON = "application/json;charset=UTF-8";
    private static final String UNAUTHORIZED_BODY =
        "{"code":401,"message":"Invalid or expired token","data":null}";
    private static final String FORBIDDEN_BODY =
        "{"code":403,"message":"Account disabled","data":null}";

    private final JwtUtil jwtUtil;
    private final UserDetailsServiceImpl userDetailsService;

    public JwtAuthFilter(JwtUtil jwtUtil, UserDetailsServiceImpl userDetailsService) {
        this.jwtUtil = jwtUtil;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HEADER);
        if (header == null || !header.startsWith(PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        String token = header.substring(PREFIX.length());
        Long userId;
        try {
            userId = jwtUtil.getUserId(token);
        } catch (Exception e) {
            log.debug("JWT parse failed: {}", e.getMessage());
            writeUnauthorized(response);
            return;
        }
        if (userId == null) {
            writeUnauthorized(response);
            return;
        }
        if (SecurityContextHolder.getContext().getAuthentication() != null) {
            chain.doFilter(request, response);
            return;
        }

        Optional<UserDetails> userDetailsOpt = userDetailsService.loadUserById(userId);
        if (userDetailsOpt.isEmpty()) {
            writeUnauthorized(response);
            return;
        }
        UserDetails userDetails = userDetailsOpt.get();
        if (!userDetails.isEnabled()) {
            writeForbidden(response);
            return;
        }
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
            userDetails, null, userDetails.getAuthorities());
        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(auth);

        chain.doFilter(request, response);
    }

    private static void writeUnauthorized(jakarta.servlet.http.HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(CONTENT_TYPE_JSON);
        response.setHeader("X-Biz-Code", "401");
        response.getWriter().write(UNAUTHORIZED_BODY);
    }

    private static void writeForbidden(jakarta.servlet.http.HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(CONTENT_TYPE_JSON);
        response.setHeader("X-Biz-Code", "403");
        response.getWriter().write(FORBIDDEN_BODY);
    }
}
