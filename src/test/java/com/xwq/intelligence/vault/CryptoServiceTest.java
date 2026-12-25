package com.xwq.intelligence.vault;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link CryptoService} 单元测试。
 *
 * <p>覆盖:</p>
 * <ul>
 *   <li>加密 → 解密 往返一致</li>
 *   <li>同一明文两次加密密文不同(IV 随机)</li>
 *   <li>null 入参返回 null</li>
 *   <li>非法 Base64 / 截断密文 抛异常</li>
 *   <li>密钥长度错误启动期拒绝</li>
 * </ul>
 */
class CryptoServiceTest {

    private static final byte[] KEY_BYTES = new byte[32];
    private CryptoService cryptoService;

    static {
        for (int i = 0; i < KEY_BYTES.length; i++) {
            KEY_BYTES[i] = (byte) i;
        }
    }

    private String keyB64;

    @BeforeEach
    void setUp() {
        keyB64 = Base64.getEncoder().encodeToString(KEY_BYTES);
        cryptoService = new CryptoService(keyB64, new String[]{"prod"});
        cryptoService.register();
    }

    @Test
    void encrypt_then_decrypt_roundtrip() {
        String plain = "hunter2-password-中文测试";
        String encrypted = CryptoService.encrypt(plain);
        assertNotNull(encrypted);
        assertNotEquals(plain, encrypted);
        assertEquals(plain, CryptoService.decrypt(encrypted));
    }

    @Test
    void encrypt_same_plain_produces_different_ciphertext() {
        String plain = "same-plain-text";
        Set<String> cipherTexts = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            cipherTexts.add(CryptoService.encrypt(plain));
        }
        // IV 随机 → 同一明文应有不同密文(允许极小概率碰撞,50 次几乎不可能)
        assertTrue(cipherTexts.size() >= 49,
            "Same plaintext should encrypt to different ciphertext (IV random)");
    }

    @Test
    void null_inputs_return_null() {
        assertNull(CryptoService.encrypt(null));
        assertNull(CryptoService.decrypt(null));
    }

    @Test
    void decrypt_invalid_base64_throws() {
        assertThrows(IllegalStateException.class,
            () -> CryptoService.decrypt("!!!not-base64!!!"));
    }

    @Test
    void decrypt_too_short_ciphertext_throws() {
        String tooShort = Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});
        assertThrows(IllegalStateException.class, () -> CryptoService.decrypt(tooShort));
    }

    @Test
    void wrong_key_fails_to_decrypt() {
        String encrypted = CryptoService.encrypt("secret");

        byte[] otherKey = new byte[32];
        for (int i = 0; i < 32; i++) otherKey[i] = (byte) (i + 1);
        CryptoService other = new CryptoService(Base64.getEncoder().encodeToString(otherKey), new String[]{"prod"});
        other.register();

        assertThrows(IllegalStateException.class, () -> CryptoService.decrypt(encrypted));
    }

    @Test
    void key_wrong_length_rejected_at_construction() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThrows(IllegalStateException.class, () -> new CryptoService(shortKey, new String[]{"prod"}));
    }

    @Test
    void key_blank_rejected_at_construction() {
        assertThrows(IllegalStateException.class, () -> new CryptoService("", new String[]{"prod"}));
        assertThrows(IllegalStateException.class, () -> new CryptoService("   ", new String[]{"prod"}));
    }

    @Test
    void key_invalid_base64_rejected() {
        assertThrows(IllegalStateException.class,
            () -> new CryptoService("not-valid-base64-!@#$", new String[]{"prod"}));
    }

    @Test
    void instance_methods_match_static_methods() {
        // 门面方法与实例方法互通：密文带随机 IV，不能直接比较密文字符串，应验证交叉解密
        String plain = "instance-vs-static";
        String viaStatic = CryptoService.encrypt(plain);
        String viaInstance = cryptoService.doEncrypt(plain);
        assertEquals(plain, cryptoService.doDecrypt(viaStatic));
        assertEquals(plain, CryptoService.decrypt(viaInstance));
    }
}