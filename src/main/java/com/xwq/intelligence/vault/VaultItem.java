package com.xwq.intelligence.vault;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * 保管箱条目:具体的用户名/密码对。
 *
 * <h3>密文直接落在实体字段里（不再用 JPA AttributeConverter）</h3>
 * <p>改造前 {@code password} 走 {@link EncryptedStringConverter}，由 Hibernate 在
 * <b>加载实体时</b>自动解密。这在引入「用户自定义密钥」后行不通：
 * 同一条记录可能用服务端主密钥加密，也可能用用户自己的密钥加密，
 * 而转换器既拿不到用户上下文，也拿不到「本次请求带来的密钥」。
 * 所以改成：实体里存的就是密文，加解密由 {@link VaultItemService} 显式完成。</p>
 *
 * <h3>字段说明</h3>
 * <ul>
 *   <li>{@code passwordCipher} → 列 {@code password_encrypted}：密码密文；</li>
 *   <li>{@code totpSecretCipher} → 列 {@code totp_secret_encrypted}：TOTP 密钥密文；</li>
 *   <li>{@code username}：用户名的<b>明文</b>；条目选择「加密用户名」时为 null；</li>
 *   <li>{@code usernameCipher} → 列 {@code username_cipher}：用户名的密文（仅加密时非空）；</li>
 *   <li>{@code usernameEncrypted}：该条目是否加密了用户名（条目级开关）；</li>
 *   <li>{@code keyType}：这条例是用哪把密钥加密的（MASTER / USER）。</li>
 * </ul>
 *
 * <p>修正 #24:显式覆盖 {@link #toString()},排除密码字段,避免日志/调试输出
 * 泄露明文密码。即便 Lombok 自动生成 toString,我们也手写覆盖。</p>
 */
@Entity
@Table(
    name = "vault_items",
    indexes = {
        @Index(name = "idx_vault_items_user", columnList = "user_id"),
        @Index(name = "idx_vault_items_app", columnList = "app_id"),
        @Index(name = "idx_vault_items_user_app", columnList = "user_id, app_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VaultItem {

    /** 用服务端主密钥加密（历史数据 / 未启用自定义密钥）。 */
    public static final String KEY_TYPE_MASTER = "MASTER";

    /** 用用户自定义密钥（PBKDF2 派生）加密。 */
    public static final String KEY_TYPE_USER = "USER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "app_id", nullable = false)
    private Long appId;

    /** 冗余字段,便于按用户过滤 + 防止跨用户访问的二次校验 */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    /**
     * 用户名明文。
     * <p>条目选择「加密用户名」时此处为 null，明文只存在于 {@code usernameCipher}。</p>
     */
    @Column(length = 255)
    private String username;

    /** 用户名密文（仅当 {@code usernameEncrypted} 为 true 时非空）。 */
    @Column(name = "username_cipher", columnDefinition = "TEXT")
    private String usernameCipher;

    /** 该条目是否加密了用户名（条目级开关）。 */
    @Column(name = "username_encrypted", nullable = false)
    @Builder.Default
    private Boolean usernameEncrypted = Boolean.FALSE;

    /** 密码密文。解密用哪把密钥由 {@link #keyType} 决定。 */
    @Column(name = "password_encrypted", nullable = false, columnDefinition = "TEXT")
    private String passwordCipher;

    /**
     * TOTP 两步验证密钥（Base32，可选）的密文。
     * <p>只用于服务端生成 6 位验证码，不在列表/详情里下发明文。没有绑定两步验证的条目为 null。</p>
     */
    @Column(name = "totp_secret_encrypted", length = 1024)
    private String totpSecretCipher;

    /**
     * 本条目的密文是用哪把密钥加密的：{@link #KEY_TYPE_MASTER} 或 {@link #KEY_TYPE_USER}。
     * <p>用户启用/停用自定义密钥时，这里会被整体改写，因此同一用户的条目理论上始终一致；
     * 保留该列是为了中途失败时仍能正确解密已有条目，不至于整批数据报废。</p>
     */
    @Column(name = "key_type", nullable = false, length = 16)
    @Builder.Default
    private String keyType = KEY_TYPE_MASTER;

    @Column(length = 500)
    private String url;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * 显式排除密码字段，避免日志/异常堆栈泄露明文。
     */
    @Override
    public String toString() {
        return "VaultItem{" +
            "id=" + id +
            ", appId=" + appId +
            ", userId=" + userId +
            ", url='" + url + '\'' +
            ", notes='" + notes + '\'' +
            ", createdAt=" + createdAt +
            ", password='[REDACTED]'" +
            '}';
    }
}
