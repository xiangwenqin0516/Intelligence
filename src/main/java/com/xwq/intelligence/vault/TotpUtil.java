package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * TOTP（RFC 6238，HMAC-SHA1，6 位，30 秒）生成工具。
 * <p>不依赖第三方库：Base32 解码与 HMAC 都用 JDK 自带能力实现。</p>
 */
public final class TotpUtil {

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    public static final int PERIOD = 30;
    public static final int DIGITS = 6;

    private TotpUtil() {}

    /**
     * 规范化密钥：支持直接粘贴 Base32 或整条 otpauth:// 链接。
     *
     * @return 大写无填充的 Base32 密钥；空输入返回 null
     * @throws BusinessException 密钥格式不合法
     */
    public static String normalizeSecret(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        if (s.toLowerCase(Locale.ROOT).startsWith("otpauth://")) {
            int qi = s.indexOf('?');
            String secret = null;
            if (qi >= 0) {
                for (String part : s.substring(qi + 1).split("&")) {
                    int eq = part.indexOf('=');
                    if (eq > 0 && "secret".equalsIgnoreCase(part.substring(0, eq))) {
                        secret = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
                        break;
                    }
                }
            }
            if (secret == null || secret.isBlank()) {
                throw new BusinessException(ErrorCode.TOTP_SECRET_INVALID, "otpauth 链接里没有 secret 参数");
            }
            s = secret;
        }
        s = s.replaceAll("\\s+", "").replace("=", "").toUpperCase(Locale.ROOT);
        if (s.length() < 8 || !s.matches("[A-Z2-7]+")) {
            throw new BusinessException(ErrorCode.TOTP_SECRET_INVALID, "TOTP 密钥应为 Base32（A-Z、2-7），至少 8 位");
        }
        return s;
    }

    /** 生成 epochSeconds 时刻的 6 位验证码 */
    public static String code(String normalizedSecret, long epochSeconds) {
        byte[] key = decodeBase32(normalizedSecret);
        long counter = epochSeconds / PERIOD;
        byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
            int otp = binary % 1_000_000;
            return String.format("%06d", otp);
        } catch (Exception e) {
            throw new IllegalStateException("TOTP 生成失败", e);
        }
    }

    /** 当前验证码剩余有效秒数（1..30） */
    public static int secondsRemaining(long epochSeconds) {
        long rem = PERIOD - (epochSeconds % PERIOD);
        return (int) (rem == 0 ? PERIOD : rem);
    }

    private static byte[] decodeBase32(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int bits = 0;
        int value = 0;
        for (int i = 0; i < s.length(); i++) {
            int idx = BASE32.indexOf(s.charAt(i));
            if (idx < 0) continue;
            value = (value << 5) | idx;
            bits += 5;
            if (bits >= 8) {
                out.write((value >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }
}
