package com.xwq.intelligence.vault;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA AttributeConverter：透明加/解密字段。
 * <p>写入时加密，读取时解密。Service 层负责决定是否脱敏。</p>
 */
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    @Override
    public String convertToDatabaseColumn(String plain) {
        return CryptoService.encrypt(plain);
    }

    @Override
    public String convertToEntityAttribute(String encrypted) {
        return CryptoService.decrypt(encrypted);
    }
}
