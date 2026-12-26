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
 * 用户的保管箱自定义密钥配置（表 {@code vault_user_keys}）。
 *
 * <p><b>这里刻意不存密钥本身</b>：只存三样东西 ——
 * <ul>
 *   <li>{@code salt}：随机盐（Base64），用于派生密钥；</li>
 *   <li>{@code iterations}：PBKDF2 迭代次数；</li>
 *   <li>{@code keyCheck}：用派生密钥加密的固定常量（Base64 密文）。</li>
 * </ul>
 * 客户端每次请求带上自己的密钥，服务端用盐派生后解密 {@code keyCheck} 校验是否正确。
 * 因此<b>数据库被整库拖走也无法解密任何条目</b>——这正是「密钥仅存用户侧」的意义。</p>
 *
 * <p>行存在 = 该用户已启用自定义密钥；删除行 = 关闭自定义密钥（条目重新用服务端主密钥加密）。</p>
 */
@Entity
@Table(
    name = "vault_user_keys",
    indexes = {
        @Index(name = "idx_vault_user_keys_user", columnList = "user_id", unique = true)
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VaultUserKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** PBKDF2 盐，Base64 编码（16 字节） */
    @Column(name = "salt", nullable = false, length = 64)
    private String salt;

    /** PBKDF2 迭代次数 */
    @Column(name = "iterations", nullable = false)
    private Integer iterations;

    /**
     * 密钥校验值：用派生密钥加密的固定常量。
     * <p>有了它，服务端能在<b>不保存密钥</b>的前提下判断「客户端这次带来的密钥对不对」，
     * 且即便整库泄露，攻击者也拿不到任何可解密条目。</p>
     */
    @Column(name = "key_check", nullable = false, length = 256)
    private String keyCheck;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
