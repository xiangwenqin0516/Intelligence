package com.xwq.intelligence.vault;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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
 * <p>password 字段经过 EncryptedStringConverter 自动加/解密。</p>
 *
 * <p>修正 #24:显式覆盖 {@link #toString()},排除 password 字段,避免日志/调试输出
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

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "app_id", nullable = false)
    private Long appId;

    /** 冗余字段,便于按用户过滤 + 防止跨用户访问的二次校验 */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 255)
    private String username;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "password_encrypted", nullable = false, length = 1024)
    private String password;

    /**
     * TOTP 两步验证密钥（Base32，可选）。
     * <p>与密码一样经 EncryptedStringConverter 加密入库；只用于服务端生成 6 位验证码，
     * 不在列表/详情里下发明文。没有绑定两步验证的条目为 null。</p>
     */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "totp_secret_encrypted", length = 1024)
    private String totpSecret;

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
     * 显式排除 password 字段，避免日志/异常堆栈泄露明文。
     */
    @Override
    public String toString() {
        return "VaultItem{" +
            "id=" + id +
            ", appId=" + appId +
            ", userId=" + userId +
            ", username='" + username + '\'' +
            ", url='" + url + '\'' +
            ", notes='" + notes + '\'' +
            ", createdAt=" + createdAt +
            ", updatedAt=" + updatedAt +
            ", password='[REDACTED]'" +
            '}';
    }
}
