package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TotpUtil} 单元测试。
 *
 * <p>验证码用 RFC 6238 附录 B 的 SHA-1 测试向量（密钥 ASCII "12345678901234567890"），
 * 6 位验证码即 8 位向量值对 10^6 取模。</p>
 */
class TotpUtilTest {

    /** Base32("12345678901234567890") */
    private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void rfc6238_sha1_vectors_match() {
        assertEquals("287082", TotpUtil.code(RFC_SECRET, 59L));
        assertEquals("081804", TotpUtil.code(RFC_SECRET, 1111111109L));
        assertEquals("050471", TotpUtil.code(RFC_SECRET, 1111111111L));
        assertEquals("005924", TotpUtil.code(RFC_SECRET, 1234567890L));
        assertEquals("279037", TotpUtil.code(RFC_SECRET, 2000000000L));
        assertEquals("353130", TotpUtil.code(RFC_SECRET, 20000000000L));
    }

    @Test
    void normalizeSecret_accepts_base32_and_otpauth_url() {
        assertNull(TotpUtil.normalizeSecret(null));
        assertNull(TotpUtil.normalizeSecret("   "));

        String expected = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertEquals(expected, TotpUtil.normalizeSecret(RFC_SECRET));
        // 小写 + 空格 + 填充 = 都能规范化
        assertEquals(expected, TotpUtil.normalizeSecret("gezd gnbv gy3t qojq gezd gnbv gy3t qojq===="));

        String otpauth = "otpauth://totp/Example:alice@example.com?secret=" + expected
            + "&issuer=Example&digits=6&period=30";
        assertEquals(expected, TotpUtil.normalizeSecret(otpauth));
    }

    @Test
    void normalizeSecret_rejects_invalid_input() {
        assertThrows(BusinessException.class, () -> TotpUtil.normalizeSecret("short"));
        assertThrows(BusinessException.class, () -> TotpUtil.normalizeSecret("0189ABCD0189ABCD")); // 0/1/8/9 不属于 Base32
        assertThrows(BusinessException.class,
            () -> TotpUtil.normalizeSecret("otpauth://totp/Example:alice?issuer=Example"));
    }

    @Test
    void secondsRemaining_is_within_period() {
        assertEquals(30, TotpUtil.secondsRemaining(0L));
        assertEquals(1, TotpUtil.secondsRemaining(59L));
        assertEquals(30, TotpUtil.secondsRemaining(60L));
        assertEquals(10, TotpUtil.secondsRemaining(20L));
        for (long t = 0; t < 300; t++) {
            int remain = TotpUtil.secondsRemaining(t);
            assertTrue(remain >= 1 && remain <= TotpUtil.PERIOD);
        }
    }
}
