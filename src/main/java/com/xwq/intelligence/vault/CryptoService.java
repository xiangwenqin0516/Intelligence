package com.xwq.intelligence.vault;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * <p>主密钥从环境变量 VAULT_MASTER_KEY 读取(Base64 编码,32 字节)。</p>
 * <p>输出格式:Base64( IV[12] || ciphertext || tag[16] )</p>
 *
 * <h3>静态门面设计</h3>
 * <p>
 * JPA {@code AttributeConverter} 由 Hibernate 实例化,无法注入 Spring Bean,因此对外保留静态方法门面。
 * 实现上通过 {@link Holder} 单例持有 Spring Bean 引用,避免使用静态可变字段带来的测试与多实例问题。
 * </p>
 *
 * <h3>Dev Mode(修正 #17)</h3>
 * <p>当 {@code spring.profiles.active=dev} 且 {@code VAULT_MASTER_KEY} 未注入时,
 * 自动生成一个随机 32 字节密钥并仅以 WARN 日志告警,方便本地开发但不影响生产。
 * 生产环境必须显式注入密钥(否则启动失败)。</p>
 */
@Component
public class CryptoService {

    private static final Logger log = LoggerFactory.getLogger(CryptoService.class);

    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    /**
     * 静态门面持有的单例 Bean 引用。
     * <p>由 {@link PostConstruct} 写入,业务代码通过 {@link #encrypt}/{@link #decrypt} 静态方法访问。</p>
     */
    private static final Holder HOLDER = new Holder();

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();
    private final boolean devModeAutoKey;

    public CryptoService(
            @Value("${app.vault.master-key:}") String masterKeyB64,
            @Value("${spring.profiles.active:prod}") String[] activeProfiles) {
        boolean dev = java.util.Arrays.asList(activeProfiles).contains("dev");
        if (isBlank(masterKeyB64)) {
            if (dev) {
                this.key = generateRandomKey();
                this.devModeAutoKey = true;
                log.warn("=========================================================");
                log.warn("[CryptoService] DEV MODE: VAULT_MASTER_KEY 未注入,已自动生成临时密钥");
                log.warn("[CryptoService] 重启后所有加密数据将无法解密!生产环境严禁使用!");
                log.warn("=========================================================");
                return;
            }
            throw new IllegalStateException(buildKeyErrorMessage("is required"));
        }
        this.key = buildKeyFromBase64(masterKeyB64);
        this.devModeAutoKey = false;
    }

    @PostConstruct
    void register() {
        HOLDER.set(this);
    }

    private static SecretKey buildKeyFromBase64(String masterKeyB64) {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(masterKeyB64);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("VAULT_MASTER_KEY must be Base64 encoded", e);
        }
        if (keyBytes.length != 32) {
            throw new IllegalStateException(buildKeyErrorMessage(
                "must be 32 bytes (256 bits) after Base64 decode, got " + keyBytes.length + " bytes"));
        }
        return new SecretKeySpec(keyBytes, "AES");
    }

    private static SecretKey generateRandomKey() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        return new SecretKeySpec(keyBytes, "AES");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String buildKeyErrorMessage(String detail) {
        return "VAULT_MASTER_KEY " + detail + " (32 bytes, Base64 encoded). "
            + "Generate one with PowerShell: "
            + "[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))";
    }

    /** 加密。委托单例实例,避免静态可变状态。 */
    public static String encrypt(String plain) {
        if (plain == null) return null;
        return HOLDER.require().doEncrypt(plain);
    }

    /** 解密。委托单例实例,避免静态可变状态。 */
    public static String decrypt(String encryptedB64) {
        if (encryptedB64 == null) return null;
        return HOLDER.require().doDecrypt(encryptedB64);
    }

    /** 实例方法:便于测试与 Mock。 */
    public String doEncrypt(String plain) {
        byte[] iv = new byte[IV_LENGTH];
        random.nextBytes(iv);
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

    /** 实例方法:便于测试与 Mock。 */
    public String doDecrypt(String encryptedB64) {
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
            byte[] plain = cipher.doFinal(cipherText);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption failed (key changed or ciphertext corrupted)", e);
        }
    }

    public boolean isDevModeAutoKey() {
        return devModeAutoKey;
    }

    /**
     * 单例 Holder。volatile + 不可变 Holder,线程安全;
     * 避免使用 static 字段存储 KEY 等可变状态。
     */
    private static final class Holder {
        private volatile CryptoService instance;

        void set(CryptoService service) {
            this.instance = service;
        }

        CryptoService require() {
            CryptoService s = instance;
            if (s == null) {
                throw new IllegalStateException("CryptoService not initialized");
            }
            return s;
        }
    }
}
