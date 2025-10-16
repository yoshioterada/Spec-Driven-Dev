package com.skishop.platform.usermanagement.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class AuditHashService {

    private static final HexFormat HEX = HexFormat.of();

    private final byte[] saltBytes;

    AuditHashService(@Value("${audit.hash.salt:local-dev-salt}") String salt) {
        this.saltBytes = salt.getBytes(StandardCharsets.UTF_8);
    }

    String hashProfileSnapshot(ProfileSnapshot snapshot) {
        String payload = String.join(
                "|",
                snapshot.firstName().trim().toLowerCase(Locale.ROOT),
                snapshot.lastName().trim().toLowerCase(Locale.ROOT),
                snapshot.email().trim().toLowerCase(Locale.ROOT),
                snapshot.locale().toLanguageTag(),
                Boolean.toString(snapshot.marketingOptIn()));
        return digest(payload);
    }

    private String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(saltBytes);
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    String hashValues(String... values) {
        String payload = Arrays.stream(values)
                .map(value -> value == null ? "" : value.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining("|"));
        return digest(payload);
    }

    record ProfileSnapshot(String firstName, String lastName, String email, java.util.Locale locale, boolean marketingOptIn) {}
}
