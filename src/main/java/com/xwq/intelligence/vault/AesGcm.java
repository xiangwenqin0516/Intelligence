package com.xwq.intelligence.vault;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM 加解密工具（按给定密钥操作）。
 *
 * <p>{@link CryptoService} 之前把这段逻辑写死在「主密钥 + 静态门面」里，只能加解密一把固定的密钥。
 * 用户自定义密钥引入后，同一份密文格式需要被两把密钥共用（服务端主密钥 / 用户自己的密钥派生出的密钥），
 * 所以把算法抽成独立工具类：格式不变 —— Base64( IV[12] || ciphertext || tag[16] )，
 * 因此历史上用主密钥加密的数据仍然可以照常解密。</p>
 *
 * <p>刻意保留 {@code IllegalStateException} 而不换异常类型：
 * {@code CryptoServiceTest} 与既有调用方都依赖它做失败判定。</p>
 */
final class AesGcm {

    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static final SecureRandom RANDOM = new SecureRandom();

    private AesGcm() {}

    /** 用指定密钥加密。 */
    static String encrypt(SecretKey key, String plain) {
        if (plain == null) return null;
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] output = new byte[IV_LENGTH + cipherText.length];
            System.arraycopy(iv, 0, output, 0, IV_LENGTH);
            System.arraycopy(cipherText, 0, output, IV_LENGTH, cipherText.length);
            return Base64.getEncoder().encodeToString(output);
        } catch (Exception e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    /** 用指定密钥解密。 */
    static String decrypt(SecretKey key, String encryptedB64) {
        if (encryptedB64 == null) return null;
        byte[] input;
        try {
            input = Base64.getDecoder().decode(encryptedB64);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Invalid Base64 ciphertext", e);
        }
        if (input.length < IV_LENGTH + 16) {
            throw new IllegalStateException("Ciphertext too short");
        }
        byte[] iv = new byte[IV_LENGTH];
        byte[] cipherText = new byte[input.length - IV_LENGTH];
        System.arraycopy(input, 0, iv, 0, IV_LENGTH);
        System.arraycopy(input, IV_LENGTH, cipherText, 0, cipherText.length);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption failed (key changed or ciphertext corrupted)", e);
        }
    }
}
