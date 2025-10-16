package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.config.FidoProperties;
import com.skishop.platform.authentication.config.MfaProperties;
import com.skishop.platform.authentication.domain.model.MfaAuditEvent;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.MfaMethodType;
import com.skishop.platform.authentication.domain.model.MfaStatus;
import com.skishop.platform.authentication.domain.repository.MfaAuditEventRepository;
import com.skishop.platform.authentication.domain.repository.MfaFidoCredentialRepository;
import com.skishop.platform.authentication.domain.repository.MfaMethodRepository;
import com.skishop.platform.authentication.dto.MfaEnrollRequest;
import com.skishop.platform.authentication.dto.MfaEnrollResponse;
import com.skishop.platform.authentication.dto.MfaVerifyRequest;
import com.skishop.platform.authentication.support.BackupCodeGenerator;
import com.skishop.platform.authentication.support.MfaErrorCode;
import com.skishop.platform.authentication.support.MfaOperationException;
import com.skishop.platform.authentication.support.MfaSecretCrypto;
import com.skishop.platform.authentication.support.MfaSecretCrypto.EncryptionResult;
import com.skishop.platform.authentication.support.TokenHash;
import com.skishop.platform.authentication.support.TotpService;
import com.skishop.platform.authentication.support.TotpService.TotpVerificationResult;
import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.util.ObjectConverter;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

class MfaCommandServiceTest {

        private final MfaMethodRepository methodRepository = mock(MfaMethodRepository.class);
        private final MfaAuditEventRepository auditEventRepository = mock(MfaAuditEventRepository.class);
        private final MfaFidoCredentialRepository fidoCredentialRepository = mock(MfaFidoCredentialRepository.class);
    private final MfaSecretCrypto secretCrypto = mock(MfaSecretCrypto.class);
    private final TotpService totpService = mock(TotpService.class);
    private final BackupCodeGenerator backupCodeGenerator = mock(BackupCodeGenerator.class);
    private final TokenHash tokenHash = new TokenHash();
    private final OutboxService outboxService = mock(OutboxService.class);
    private final MfaProperties properties = new MfaProperties(
            "SkiShop Auth",
            "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo=",
            20,
            6,
            Duration.ofSeconds(30),
            1,
            10,
            10);
    private final FidoProperties fidoProperties = new FidoProperties(
            "auth.skishop.local",
            "SkiShop RP",
            32,
            Duration.ofSeconds(120),
            Duration.ofSeconds(60),
            List.of("https://auth.skishop.local"),
            List.of(-7, -257));

    private final ObjectConverter objectConverter = new ObjectConverter();
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private MfaCommandService service;

    @BeforeEach
    void setUp() {
        WebAuthnManager webAuthnManager = WebAuthnManager.createNonStrictWebAuthnManager(objectConverter);
        service = new MfaCommandService(methodRepository, auditEventRepository, secretCrypto, totpService,
                backupCodeGenerator, tokenHash, outboxService, properties, fidoProperties,
                fidoCredentialRepository, objectConverter, webAuthnManager, meterRegistry);
    }

    @Test
    void shouldEnrolTotpMethod() {
        when(methodRepository.findByUserIdAndTypeAndStatusNot("user-123", MfaMethodType.TOTP, MfaStatus.DISABLED))
                .thenReturn(Optional.empty());
        when(totpService.generateSecret()).thenReturn("SECRET123");
        when(secretCrypto.encrypt("SECRET123")).thenReturn(new EncryptionResult("ciphertext", "iv"));
        when(backupCodeGenerator.generateCodes()).thenReturn(List.of("CODEONE", "CODETWO"));
        when(totpService.buildOtpAuthUri("SkiShop Auth", "user-123", "SECRET123")).thenReturn("otpauth://uri");
        when(methodRepository.save(any(MfaMethod.class))).thenAnswer(invocation -> {
            MfaMethod method = invocation.getArgument(0);
            method.setId("01HMFAENROL1234567890");
            return method;
        });

        MfaEnrollResponse response = service.enrol("user-123", new MfaEnrollRequest(MfaMethodType.TOTP, null), "user-123");

        assertThat(response.methodId()).isEqualTo("01HMFAENROL1234567890");
        assertThat(response.secret()).isEqualTo("SECRET123");
        assertThat(response.otpAuthUri()).isEqualTo("otpauth://uri");
        assertThat(response.backupCodes()).containsExactlyInAnyOrder("CODEONE", "CODETWO");
        assertThat(response.status()).isEqualTo(MfaStatus.PENDING);
        assertThat(response.fidoOptions()).isNull();

        ArgumentCaptor<MfaMethod> methodCaptor = ArgumentCaptor.forClass(MfaMethod.class);
        verify(methodRepository).save(methodCaptor.capture());
        MfaMethod persisted = methodCaptor.getValue();
        assertThat(persisted.getUserId()).isEqualTo("user-123");
        assertThat(persisted.getSecretCiphertext()).isEqualTo("ciphertext");
        assertThat(persisted.getSecretIv()).isEqualTo("iv");
        assertThat(persisted.getIssuer()).isEqualTo("SkiShop Auth");
        assertThat(persisted.getBackupCodes())
                .extracting(code -> code.getCodeHash())
                .containsExactlyInAnyOrder(tokenHash.hash("CODEONE"), tokenHash.hash("CODETWO"));
        assertThat(persisted.getAuditEvents()).isNotEmpty();
        verify(auditEventRepository).flush();
        verify(outboxService, never()).enqueueMfaStatusChanged(any());
    }

    @Test
    void shouldActivateMethodOnSuccessfulVerification() {
        MfaMethod method = new MfaMethod();
        method.setId("01HMETHOD123");
        method.setUserId("user-123");
        method.setType(MfaMethodType.TOTP);
        method.setStatus(MfaStatus.PENDING);
        method.setSecretCiphertext("ciphertext");
        method.setSecretIv("iv");
        when(methodRepository.findById("01HMETHOD123")).thenReturn(Optional.of(method));
        when(secretCrypto.decryptToString("ciphertext", "iv")).thenReturn("SECRET123");
        when(totpService.verifyCode(eq("SECRET123"), eq("123456"), any()))
                .thenReturn(TotpVerificationResult.valid(42L));

        service.verify("user-123", new MfaVerifyRequest("01HMETHOD123", "123456"), "user-123");

        assertThat(method.getStatus()).isEqualTo(MfaStatus.ACTIVE);
        assertThat(method.getLastVerifiedCounter()).isEqualTo(42L);
        assertThat(method.getVerifiedAt()).isNotNull();
        assertThat(method.getAuditEvents())
                .extracting(MfaAuditEvent::getAction)
                .contains("VERIFICATION_SUCCEEDED");
        verify(methodRepository).save(method);
        verify(outboxService).enqueueMfaStatusChanged(method);
        assertThat(meterRegistry.counter("auth.mfa.failure.rate", "method", "TOTP", "reason", "invalid_otp")
                .count()).isZero();
    }

    @Test
    void shouldRecordAuditAndThrowWhenOtpInvalid() {
        MfaMethod method = new MfaMethod();
        method.setId("01HMETHOD124");
        method.setUserId("user-123");
        method.setType(MfaMethodType.TOTP);
        method.setStatus(MfaStatus.PENDING);
        method.setSecretCiphertext("ciphertext");
        method.setSecretIv("iv");
        when(methodRepository.findById("01HMETHOD124")).thenReturn(Optional.of(method));
        when(secretCrypto.decryptToString("ciphertext", "iv")).thenReturn("SECRET123");
        when(totpService.verifyCode(eq("SECRET123"), eq("000000"), any()))
                .thenReturn(TotpVerificationResult.invalid());

        MfaOperationException exception = assertThrows(MfaOperationException.class,
                () -> service.verify("user-123", new MfaVerifyRequest("01HMETHOD124", "000000"), "user-123"));

        assertThat(exception.errorCode()).isEqualTo(MfaErrorCode.OTP_INVALID);
        assertThat(method.getStatus()).isEqualTo(MfaStatus.PENDING);
        assertThat(method.getAuditEvents())
                .extracting(MfaAuditEvent::getAction)
                .contains("VERIFICATION_FAILED");
        verify(methodRepository).save(method);
        verify(outboxService, never()).enqueueMfaStatusChanged(any());
        assertThat(meterRegistry.counter("auth.mfa.failure.rate", "method", "TOTP", "reason", "invalid_otp")
                .count()).isEqualTo(1.0d);
    }

    @Test
    void shouldDisableMethodAndPublishEvent() {
        MfaMethod method = new MfaMethod();
        method.setId("01HMETHOD125");
        method.setUserId("user-456");
        method.setType(MfaMethodType.TOTP);
        method.setStatus(MfaStatus.ACTIVE);
        method.setSecretCiphertext("ciphertext");
        method.setSecretIv("iv");
        when(methodRepository.findById("01HMETHOD125")).thenReturn(Optional.of(method));

        service.disable("user-456", "01HMETHOD125", "user-456", false);

        assertThat(method.getStatus()).isEqualTo(MfaStatus.DISABLED);
        assertThat(method.getAuditEvents())
                .extracting(MfaAuditEvent::getAction)
                .contains("METHOD_DISABLED");
        verify(methodRepository).save(method);
        verify(outboxService).enqueueMfaStatusChanged(method);
    }

    @Test
    void shouldRejectDisableWhenNotOwnerAndNoOverride() {
        MfaMethod method = new MfaMethod();
        method.setId("01HMETHOD126");
        method.setUserId("owner-001");
        method.setType(MfaMethodType.TOTP);
        method.setStatus(MfaStatus.ACTIVE);
        when(methodRepository.findById("01HMETHOD126")).thenReturn(Optional.of(method));

        MfaOperationException exception = assertThrows(MfaOperationException.class,
                () -> service.disable("user-789", "01HMETHOD126", "user-789", false));

        assertThat(exception.errorCode()).isEqualTo(MfaErrorCode.METHOD_NOT_FOUND);
        verify(methodRepository, never()).save(any());
        verify(outboxService, never()).enqueueMfaStatusChanged(any());
    }
}
