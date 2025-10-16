package com.skishop.platform.authentication.support;

import com.skishop.platform.authentication.config.MfaProperties;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class BackupCodeGenerator {

    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final MfaProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public BackupCodeGenerator(MfaProperties properties) {
        this.properties = properties;
    }

    public List<String> generateCodes() {
        int count = properties.backupCodeCount();
        int length = properties.backupCodeLength();
        Set<String> codes = new HashSet<>();
        while (codes.size() < count) {
            codes.add(generateCode(length));
        }
        return new ArrayList<>(codes);
    }

    private String generateCode(int length) {
        char[] buffer = new char[length];
        for (int i = 0; i < length; i++) {
            buffer[i] = ALPHABET[secureRandom.nextInt(ALPHABET.length)];
        }
        return new String(buffer);
    }
}
