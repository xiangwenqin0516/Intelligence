package com.xwq.intelligence.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 客户端 IP 解析（L2）。
 *
 * <h3>为什么取 X-Forwarded-For 的最后一段</h3>
 * <p>nginx 的 {@code $proxy_add_x_forwarded_for} 语义是「<b>追加</b>」：
 * {@code X-Forwarded-For: &lt;客户端发来的原值&gt;, <真实对端 IP>}。
 * 客户端可以随便伪造前面的段，但最后一段一定是离服务最近的那一层代理观察到的对端地址。</p>
 *
 * <p>原先取第一段等于直接采信客户端自报值，绑定审计里的来源 IP 可任意伪造。</p>
 *
 * <p>另外：没有可信代理直接暴露时，XFF 整段都是伪造的，所以末段还必须是合法的 IP 字面量，
 * 否则回退到 {@code remoteAddr}（TCP 连接的真实对端）。</p>
 */
public final class ClientIpResolver {

    private static final String XFF_HEADER = "X-Forwarded-For";

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        String header = request.getHeader(XFF_HEADER);
        if (header != null && !header.isBlank()) {
            String[] parts = header.split(",");
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = parts[i].trim();
                if (candidate.isEmpty()) {
                    continue;
                }
                return isIpLiteral(candidate) ? candidate : request.getRemoteAddr();
            }
        }
        return request.getRemoteAddr();
    }

    /** 只做字面量校验（绝不做 DNS 解析，避免 {@code InetAddress.getByName} 的阻塞与注入面）。 */
    private static boolean isIpLiteral(String s) {
        if (s.length() > 45) {
            return false;
        }
        if (s.indexOf(':') >= 0) {
            // IPv6（含 ::ffff:1.2.3.4 这种 IPv4-mapped 形式）
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!hex && c != ':' && c != '.') {
                    return false;
                }
            }
            return true;
        }
        String[] seg = s.split("\\.");
        if (seg.length != 4) {
            return false;
        }
        for (String p : seg) {
            if (p.isEmpty() || p.length() > 3) {
                return false;
            }
            for (int i = 0; i < p.length(); i++) {
                if (!Character.isDigit(p.charAt(i))) {
                    return false;
                }
            }
            if (Integer.parseInt(p) > 255) {
                return false;
            }
        }
        return true;
    }
}
