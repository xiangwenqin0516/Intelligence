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
 * 保管箱条目：具体的用户名/密码对。
 * <p>password 字段经过 EncryptedStringConverter 自动加/解密。</p>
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

    /** 冗余字段，便于按用户过滤 + 防止跨用户访问的二次校验 */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 255)
    private String username;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "password_encrypted", nullable = false, length = 1024)
    private String password;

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
}
