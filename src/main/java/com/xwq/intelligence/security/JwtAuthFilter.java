package com.xwq.intelligence.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;
import java.util.Optional;

/**
 * JWT 认证过滤器：每个请求解析 Authorization 头，把 user 放进 SecurityContext。
 * 解析失败时直接放行（不报错），由 Spring Security 的后续过滤器统一返回 401。
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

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
        if (header == null) {
            log.info("AUTH_FILTER: no Authorization header, path={}", request.getRequestURI());
            chain.doFilter(request, response);
            return;
        }
        if (!header.startsWith(PREFIX)) {
            log.warn("AUTH_FILTER: bad header format, path={}, headerPrefix={}",
                request.getRequestURI(),
                header.length() > 20 ? header.substring(0, 20) + "..." : header);
            chain.doFilter(request, response);
            return;
        }

        String token = header.substring(PREFIX.length());
        try {
            Long userId = jwtUtil.getUserId(token);
            if (userId == null) {
                log.warn("AUTH_FILTER: token parsed but userId is null, path={}", request.getRequestURI());
                chain.doFilter(request, response);
                return;
            }
            if (SecurityContextHolder.getContext().getAuthentication() != null) {
                chain.doFilter(request, response);
                return;
            }
            Optional<UserDetails> userDetailsOpt = userDetailsService.loadUserById(userId);
            if (userDetailsOpt.isPresent()) {
                UserDetails userDetails = userDetailsOpt.get();
                // M3: 改密 / 管理员重置密码后 token_version 自增，旧 JWT 立即失效
                Integer tokenVersion = jwtUtil.getTokenVersion(token);
                int currentVersion = (userDetails instanceof UserPrincipal principal)
                    ? principal.getTokenVersion() : 0;
                if (tokenVersion == null || tokenVersion != currentVersion) {
                    log.warn("AUTH_FILTER: userId={} token version mismatch (token={}, current={}), reject",
                        userId, tokenVersion, currentVersion);
                } else if (!userDetails.isEnabled()) {
                    log.warn("AUTH_FILTER: userId={} is disabled, reject", userId);
                } else {
                    Collection<? extends GrantedAuthority> auths = userDetails.getAuthorities();
                    log.info("AUTH_FILTER: userId={}, enabled=true, authorities={}",
                        userId, auths.stream().map(GrantedAuthority::getAuthority).toList());
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                        userDetails, null, auths);
                    auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } else {
                log.warn("AUTH_FILTER: userId={} not found in DB, path={}", userId, request.getRequestURI());
            }
        } catch (Exception e) {
            log.warn("AUTH_FILTER: JWT parse failed: {}", e.getMessage());
        }

        chain.doFilter(request, response);
    }
}
