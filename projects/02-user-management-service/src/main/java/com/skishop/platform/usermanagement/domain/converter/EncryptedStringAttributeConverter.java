package com.skishop.platform.usermanagement.domain.converter;

import com.skishop.platform.usermanagement.security.EncryptionService;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.util.StringUtils;

@Converter(autoApply = false)
public class EncryptedStringAttributeConverter implements AttributeConverter<String, String> {

    private static volatile EncryptionService encryptionService;

    public static void setEncryptionService(EncryptionService encryptionService) {
        EncryptedStringAttributeConverter.encryptionService = encryptionService;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || !StringUtils.hasText(attribute)) {
            return attribute;
        }
        ensureInitialized();
        return encryptionService.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || !StringUtils.hasText(dbData)) {
            return dbData;
        }
        ensureInitialized();
        return encryptionService.decrypt(dbData);
    }

    private static void ensureInitialized() {
        if (encryptionService == null) {
            throw new IllegalStateException("EncryptionService not initialized for EncryptedStringAttributeConverter");
        }
    }
}
