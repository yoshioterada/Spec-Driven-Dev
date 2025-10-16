package com.skishop.platform.authentication.support;

import com.skishop.platform.authentication.config.MfaProperties;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.commons.codec.binary.Base32;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

@Component
public class TotpService {

    private static final String HMAC_ALGORITHM = "HmacSHA1";
    private static final String OTP_SCHEME = "otpauth://totp/%s:%s?secret=%s&issuer=%s&digits=%d&period=%d";

    private final MfaProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Base32 base32 = new Base32();

    public TotpService(MfaProperties properties) {
        this.properties = properties;
    }

    public String generateSecret() {
        byte[] buffer = new byte[properties.secretLengthBytes()];
        secureRandom.nextBytes(buffer);
        return base32.encodeToString(buffer).replace("=", "").toUpperCase(Locale.US);
    }

    public TotpVerificationResult verifyCode(String secret, String code, Instant timestamp) {
        if (secret == null || secret.isBlank()) {
            return TotpVerificationResult.invalid();
        }
        if (code == null || code.isBlank()) {
            return TotpVerificationResult.invalid();
        }
        String normalizedCode = code.trim();
        if (!normalizedCode.chars().allMatch(Character::isDigit)) {
            return TotpVerificationResult.invalid();
        }
        long counter = counter(timestamp);
        int window = properties.verificationWindow();
        for (int i = -window; i <= window; i++) {
            int expected = generateCode(secret, counter + i);
            if (String.format("%0" + properties.totpDigits() + "d", expected).equals(normalizedCode)) {
                return TotpVerificationResult.valid(counter + i);
            }
        }
        return TotpVerificationResult.invalid();
    }

    public long counter(Instant timestamp) {
    long period = properties.totpPeriod().getSeconds();
        if (period <= 0) {
            throw new IllegalStateException("TOTP period must be greater than zero");
        }
        return Math.floorDiv(timestamp.getEpochSecond(), period);
    }

    public int generateCode(String secret, long counter) {
        try {
            byte[] keyBytes = base32.decode(secret.toUpperCase(Locale.US));
            SecretKeySpec key = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(key);

            ByteBuffer buffer = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
            buffer.putLong(counter);
            byte[] hmac = mac.doFinal(buffer.array());

            int offset = hmac[hmac.length - 1] & 0x0F;
            int binary = ((hmac[offset] & 0x7F) << 24)
                    | ((hmac[offset + 1] & 0xFF) << 16)
                    | ((hmac[offset + 2] & 0xFF) << 8)
                    | (hmac[offset + 3] & 0xFF);
            int mod = (int) Math.pow(10, properties.totpDigits());
            return binary % mod;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to generate TOTP code", ex);
        }
    }

    public String buildOtpAuthUri(String issuer, String accountName, String secret) {
        Assert.hasText(issuer, "issuer must not be blank");
        Assert.hasText(accountName, "accountName must not be blank");
        Assert.hasText(secret, "secret must not be blank");
        int digits = properties.totpDigits();
    long period = properties.totpPeriod().getSeconds();
        return String.format(Locale.US, OTP_SCHEME,
                urlEncode(issuer),
                urlEncode(accountName),
                secret,
                urlEncode(issuer),
                digits,
                period);
    }

    private String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    public record TotpVerificationResult(boolean valid, long counter) {

        public static TotpVerificationResult valid(long counter) {
            return new TotpVerificationResult(true, counter);
        }

        public static TotpVerificationResult invalid() {
            return new TotpVerificationResult(false, -1);
        }
    }
}
