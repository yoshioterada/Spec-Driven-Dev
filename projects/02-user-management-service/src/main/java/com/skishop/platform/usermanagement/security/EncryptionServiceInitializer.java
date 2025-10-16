package com.skishop.platform.usermanagement.security;

import com.skishop.platform.usermanagement.domain.converter.EncryptedStringAttributeConverter;
import org.springframework.stereotype.Component;

@Component
public class EncryptionServiceInitializer {

    public EncryptionServiceInitializer(EncryptionService encryptionService) {
        EncryptedStringAttributeConverter.setEncryptionService(encryptionService);
    }
}
