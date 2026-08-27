package com.xwq.intelligence.vault;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM 加密服务。
 * <p>主密钥从环境变量 VAULT_MASTER_KEY 读取（Base64 编码，32 字节）。</p>
 * <p>输出格式：Base64( IV[12] || ciphertext || tag[16] )</p>
 * <p>使用静态方法 + 启动初始化，因为 JPA AttributeConverter 无法注入 Spring Bean。</p>
 */
@Component
public class CryptoService {

    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static SecretKey KEY;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Value("${app.vault.master-key:}")
    private String masterKeyB64;

    @PostConstruct
    public void init() {
        if (masterKeyB64 == null || masterKeyB64.isBlank()) {
            throw new IllegalStateException(
                "VAULT_MASTER_KEY is required (32 bytes, Base64 encoded). "
                + "Generate one with PowerShell: "
                + "[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(masterKeyB64);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("VAULT_MASTER_KEY must be Base64 encoded", e);
        }
        if (keyBytes.length != 32) {
            throw new IllegalStateException(
                "VAULT_MASTER_KEY must be 32 bytes (256 bits) after Base64 decode, got "
                + keyBytes.length + " bytes");
        }
        KEY = new SecretKeySpec(keyBytes, "AES");
    }

    public static String encrypt(String plain) {
        if (plain == null) return null;
        ensureKey();
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, KEY, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] output = new byte[IV_LENGTH + cipherText.length];
            System.arraycopy(iv, 0, output, 0, IV_LENGTH);
            System.arraycopy(cipherText, 0, output, IV_LENGTH, cipherText.length);
            return Base64.getEncoder().encodeToString(output);
        } catch (Exception e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public static String decrypt(String encryptedB64) {
        if (encryptedB64 == null) return null;
        ensureKey();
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
            cipher.init(Cipher.DECRYPT_MODE, KEY, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(cipherText);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption failed (key changed or ciphertext corrupted)", e);
        }
    }

    private static void ensureKey() {
        if (KEY == null) {
            throw new IllegalStateException("CryptoService not initialized");
        }
    }
}
