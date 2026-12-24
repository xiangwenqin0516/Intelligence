package com.xwq.intelligence.docwallet;

import com.xwq.intelligence.vault.EncryptedStringConverter;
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
import java.time.LocalDate;

/**
 * 证件与卡包条目（身份证、护照、驾驶证、银行卡等）。
 * <p>{@code number} 经 {@link EncryptedStringConverter} 透明加/解密入库；
 * 列表/详情只返回掩码，明文仅通过 reveal 接口获取。</p>
 */
@Entity
@Table(
    name = "doc_cards",
    indexes = {
        @Index(name = "idx_doc_cards_user", columnList = "user_id")
    }
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocCard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String name;

    /** ID_CARD / PASSPORT / DRIVER_LICENSE / BANK_CARD / SOCIAL_SECURITY / VEHICLE_LICENSE / OTHER */
    @Column(name = "doc_type", nullable = false, length = 30)
    private String docType;

    /** 持证人姓名 */
    @Column(name = "holder_name", length = 100)
    private String holderName;

    /** 证件号码（加密入库，可空） */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "number_encrypted", length = 512)
    private String number;

    @Column(name = "issued_at")
    private LocalDate issuedAt;

    /** 有效期至（可空） */
    @Column(name = "expires_at")
    private LocalDate expiresAt;

    /** 提前提醒天数（1..365） */
    @Column(name = "remind_days", nullable = false)
    @Builder.Default
    private int remindDays = 60;

    @Column(nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * 显式排除 number 字段，避免日志/异常堆栈泄露明文号码。
     */
    @Override
    public String toString() {
        return "DocCard{" +
            "id=" + id +
            ", userId=" + userId +
            ", name='" + name + '\'' +
            ", docType='" + docType + '\'' +
            ", holderName='" + holderName + '\'' +
            ", issuedAt=" + issuedAt +
            ", expiresAt=" + expiresAt +
            ", remindDays=" + remindDays +
            ", enabled=" + enabled +
            ", number='[REDACTED]'" +
            '}';
    }
}
