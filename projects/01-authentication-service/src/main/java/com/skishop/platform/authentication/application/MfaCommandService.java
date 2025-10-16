package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.config.FidoProperties;
import com.skishop.platform.authentication.config.MfaProperties;
import com.skishop.platform.authentication.domain.model.MfaAuditEvent;
import com.skishop.platform.authentication.domain.model.MfaBackupCode;
import com.skishop.platform.authentication.domain.model.MfaFidoCredential;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.MfaMethodType;
import com.skishop.platform.authentication.domain.model.MfaStatus;
import com.skishop.platform.authentication.domain.repository.MfaAuditEventRepository;
import com.skishop.platform.authentication.domain.repository.MfaFidoCredentialRepository;
import com.skishop.platform.authentication.domain.repository.MfaMethodRepository;
import com.skishop.platform.authentication.dto.FidoAuthenticatorSelection;
import com.skishop.platform.authentication.dto.FidoCredentialParameter;
import com.skishop.platform.authentication.dto.FidoPublicKeyCredentialRpEntity;
import com.skishop.platform.authentication.dto.FidoPublicKeyCredentialUserEntity;
import com.skishop.platform.authentication.dto.FidoRegistrationOptions;
import com.skishop.platform.authentication.dto.FidoRegistrationStartRequest;
import com.skishop.platform.authentication.dto.FidoRegistrationFinishRequest;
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
import com.webauthn4j.converter.exception.DataConversionException;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.AuthenticatorTransport;
import com.webauthn4j.data.RegistrationData;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.RegistrationRequest;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.validator.exception.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MfaCommandService {

    private static final Logger log = LoggerFactory.getLogger(MfaCommandService.class);

    private final MfaMethodRepository methodRepository;
    private final MfaAuditEventRepository auditEventRepository;
    private final MfaSecretCrypto secretCrypto;
    private final TotpService totpService;
    private final BackupCodeGenerator backupCodeGenerator;
    private final TokenHash tokenHash;
    private final OutboxService outboxService;
    private final MfaProperties mfaProperties;
    private final FidoProperties fidoProperties;
    private final MfaFidoCredentialRepository fidoCredentialRepository;
    private final ObjectConverter objectConverter;
    private final WebAuthnManager webAuthnManager;
    private final MeterRegistry meterRegistry;
    private final SecureRandom secureRandom = new SecureRandom();

    public MfaCommandService(MfaMethodRepository methodRepository,
        MfaAuditEventRepository auditEventRepository,
            MfaSecretCrypto secretCrypto,
            TotpService totpService,
            BackupCodeGenerator backupCodeGenerator,
            TokenHash tokenHash,
            OutboxService outboxService,
            MfaProperties mfaProperties,
            FidoProperties fidoProperties,
            MfaFidoCredentialRepository fidoCredentialRepository,
            ObjectConverter objectConverter,
            WebAuthnManager webAuthnManager,
            MeterRegistry meterRegistry) {
        this.methodRepository = Objects.requireNonNull(methodRepository, "methodRepository must not be null");
        this.auditEventRepository = Objects.requireNonNull(auditEventRepository, "auditEventRepository must not be null");
        this.secretCrypto = Objects.requireNonNull(secretCrypto, "secretCrypto must not be null");
        this.totpService = Objects.requireNonNull(totpService, "totpService must not be null");
        this.backupCodeGenerator = Objects.requireNonNull(backupCodeGenerator, "backupCodeGenerator must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.outboxService = Objects.requireNonNull(outboxService, "outboxService must not be null");
        this.mfaProperties = Objects.requireNonNull(mfaProperties, "mfaProperties must not be null");
        this.fidoProperties = Objects.requireNonNull(fidoProperties, "fidoProperties must not be null");
        this.fidoCredentialRepository = Objects.requireNonNull(fidoCredentialRepository,
                "fidoCredentialRepository must not be null");
        this.objectConverter = Objects.requireNonNull(objectConverter, "objectConverter must not be null");
        this.webAuthnManager = Objects.requireNonNull(webAuthnManager, "webAuthnManager must not be null");
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    private MfaEnrollResponse enrolTotp(String userId, String actor) {
        Optional<MfaMethod> existing = methodRepository.findByUserIdAndTypeAndStatusNot(userId, MfaMethodType.TOTP,
            MfaStatus.DISABLED);

        MfaMethod method = existing.map(current -> {
            if (current.getSecretCiphertext() != null) {
                throw new MfaOperationException(MfaErrorCode.METHOD_ALREADY_ACTIVE,
                    "User already has an active or pending TOTP enrolment");
            }
            current.setIssuer(mfaProperties.issuer());
            current.setAccountName(userId);
            current.setSecretVersion(0);
            current.setPendingChallengeCiphertext(null);
            current.setPendingChallengeIv(null);
            current.setPendingChallengeExpiresAt(null);
            current.removeBackupCodes();
            return current;
        }).orElseGet(() -> {
            MfaMethod stub = new MfaMethod();
            stub.setUserId(userId);
            stub.setType(MfaMethodType.TOTP);
            stub.setStatus(MfaStatus.PENDING);
            stub.setIssuer(mfaProperties.issuer());
            stub.setAccountName(userId);
            stub.setSecretVersion(0);
            return stub;
        });

        String secret = totpService.generateSecret();
        EncryptionResult encryptionResult = secretCrypto.encrypt(secret);

        method.setSecretCiphertext(encryptionResult.cipherText());
        method.setSecretIv(encryptionResult.initializationVector());
        method.setSecretVersion(1);
        method.setPendingChallengeCiphertext(null);
        method.setPendingChallengeIv(null);
        method.setPendingChallengeExpiresAt(null);

        List<String> backupCodes = List.copyOf(backupCodeGenerator.generateCodes());
        method.removeBackupCodes();
        for (String backupCode : backupCodes) {
            MfaBackupCode entity = new MfaBackupCode();
            entity.setCodeHash(tokenHash.hash(backupCode));
            method.addBackupCode(entity);
        }

        method.addAuditEvent(audit(userId, method, "ENROLLMENT_REQUESTED", actor,
            Map.of("methodType", method.getType().name())));

        MfaMethod saved = methodRepository.save(method);
        auditEventRepository.flush();

        String otpUri = totpService.buildOtpAuthUri(method.getIssuer(), method.getAccountName(), secret);
        log.info("Created TOTP MFA enrolment methodId={} userHash={} actorHash={}",
            saved.getId(), hashIdentifier(userId), hashIdentifier(actor));

        return new MfaEnrollResponse(saved.getId(), secret, otpUri, backupCodes, saved.getStatus(), null);
    }

    private MfaEnrollResponse enrolFido(String userId, FidoRegistrationStartRequest optionsRequest, String actor) {
    if (optionsRequest == null) {
        throw new MfaOperationException(MfaErrorCode.INVALID_REQUEST,
            "FIDO registration parameters are required");
    }

    MfaMethod method = methodRepository.findByUserIdAndTypeAndStatusNot(userId, MfaMethodType.FIDO2,
            MfaStatus.DISABLED)
        .orElseGet(() -> {
            MfaMethod newMethod = new MfaMethod();
            newMethod.setUserId(userId);
            newMethod.setType(MfaMethodType.FIDO2);
            newMethod.setStatus(MfaStatus.PENDING);
            newMethod.setSecretVersion(0);
            newMethod.setSecretCiphertext(null);
            newMethod.setSecretIv(null);
            newMethod.setIssuer(null);
            newMethod.setAccountName(null);
            newMethod.addAuditEvent(audit(userId, newMethod, "METHOD_INITIALIZED", actor,
                Map.of("methodType", MfaMethodType.FIDO2.name())));
            return newMethod;
        });

    byte[] challengeBytes = new byte[fidoProperties.challengeLength()];
    secureRandom.nextBytes(challengeBytes);
    String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeBytes);

    EncryptionResult challengeEncryption = secretCrypto.encrypt(challengeBytes);
    method.setPendingChallengeCiphertext(challengeEncryption.cipherText());
    method.setPendingChallengeIv(challengeEncryption.initializationVector());
    method.setPendingChallengeExpiresAt(Instant.now().plus(fidoProperties.registrationTimeout()));

    method.addAuditEvent(audit(userId, method, "FIDO_REGISTRATION_CHALLENGE", actor,
        Map.of("expiresAt", method.getPendingChallengeExpiresAt())));

    MfaMethod saved = methodRepository.save(method);
    auditEventRepository.flush();

    String userHandle = buildUserHandle(userId, saved.getId());
    FidoPublicKeyCredentialUserEntity userEntity = new FidoPublicKeyCredentialUserEntity(userHandle, userId, userId);

    List<FidoCredentialParameter> credentialParameters = fidoProperties.allowedAlgorithms().stream()
        .map(alg -> new FidoCredentialParameter("public-key", alg))
        .toList();

    boolean requireResidentKey = Boolean.TRUE.equals(optionsRequest.residentKey());
    String residentKeyRequirement = requireResidentKey ? "required" : "discouraged";
    FidoAuthenticatorSelection authenticatorSelection = new FidoAuthenticatorSelection(
        optionsRequest.authenticatorAttachment(),
        requireResidentKey,
        residentKeyRequirement,
        optionsRequest.userVerification());

    List<String> excludeCredentials = saved.getFidoCredentials().stream()
        .map(MfaFidoCredential::getCredentialId)
        .toList();

    FidoRegistrationOptions registrationOptions = new FidoRegistrationOptions(
        challenge,
        new FidoPublicKeyCredentialRpEntity(fidoProperties.rpName(), fidoProperties.rpId()),
        userEntity,
        credentialParameters,
        authenticatorSelection,
        optionsRequest.attestation() ? "direct" : "none",
    fidoProperties.registrationTimeout().toMillis(),
    excludeCredentials,
        method.getPendingChallengeExpiresAt());

    log.info("Prepared FIDO registration challenge userHash={} methodId={} actorHash={}",
        hashIdentifier(userId), saved.getId(), hashIdentifier(actor));

    return new MfaEnrollResponse(saved.getId(), null, null, List.of(), saved.getStatus(), registrationOptions);
    }

    @Transactional
    public void completeFidoRegistration(String userId, FidoRegistrationFinishRequest request, String actor) {
    Objects.requireNonNull(userId, "userId must not be null");
    Objects.requireNonNull(request, "request must not be null");

    MfaMethod method = methodRepository.findById(request.methodId())
        .orElseThrow(() -> new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
            "MFA method not found"));

    if (!Objects.equals(method.getUserId(), userId)) {
        throw new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
            "MFA method not found for user");
    }
    if (method.getType() != MfaMethodType.FIDO2) {
        throw new MfaOperationException(MfaErrorCode.METHOD_UNSUPPORTED,
            "Only FIDO2 methods support this operation");
    }

    byte[] challengeBytes = requireActiveFidoChallenge(method);

    byte[] attestationObject;
    byte[] clientDataJson;
    try {
        attestationObject = Base64.getUrlDecoder().decode(request.attestationObject());
        clientDataJson = Base64.getUrlDecoder().decode(request.clientDataJson());
    } catch (IllegalArgumentException ex) {
        throw new MfaOperationException(MfaErrorCode.INVALID_REQUEST,
            "FIDO attestation payload is not valid base64url", ex);
    }

    Set<String> transportHints = request.transports() == null ? Set.of() : new HashSet<>(request.transports());
    RegistrationRequest registrationRequest = transportHints.isEmpty()
        ? new RegistrationRequest(attestationObject, clientDataJson)
        : new RegistrationRequest(attestationObject, clientDataJson, transportHints);

    RegistrationData registrationData;
    try {
        registrationData = webAuthnManager.parse(registrationRequest);
    } catch (DataConversionException ex) {
        throw new MfaOperationException(MfaErrorCode.ATTESTATION_INVALID,
            "Unable to parse FIDO attestation payload", ex);
    }

    Origin origin = registrationData.getCollectedClientData().getOrigin();
    if (!isOriginAllowed(origin)) {
        throw new MfaOperationException(MfaErrorCode.INVALID_REQUEST,
            "FIDO attestation origin is not allowed");
    }

    DefaultChallenge challenge = new DefaultChallenge(challengeBytes);
    ServerProperty serverProperty = new ServerProperty(origin, fidoProperties.rpId(), challenge, null);
    boolean userVerificationRequired = request.userVerificationInitialized();
    RegistrationParameters registrationParameters = new RegistrationParameters(serverProperty,
        userVerificationRequired, true);

    try {
        registrationData = webAuthnManager.validate(registrationData, registrationParameters);
    } catch (ValidationException | DataConversionException ex) {
        throw new MfaOperationException(MfaErrorCode.ATTESTATION_INVALID,
            "FIDO attestation validation failed", ex);
    }

    AttestedCredentialData credentialData = registrationData.getAttestationObject()
        .getAuthenticatorData().getAttestedCredentialData();
    if (credentialData == null) {
        throw new MfaOperationException(MfaErrorCode.ATTESTATION_INVALID,
            "FIDO attestation did not contain credential data");
    }

    String credentialId = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(credentialData.getCredentialId());
    if (!credentialId.equals(request.credentialId())) {
        throw new MfaOperationException(MfaErrorCode.INVALID_REQUEST,
            "Credential identifier mismatch with attestation response");
    }

    fidoCredentialRepository.findByCredentialId(credentialId).ifPresent(existing -> {
        throw new MfaOperationException(MfaErrorCode.CREDENTIAL_CONFLICT,
            "FIDO credential already registered");
    });

    byte[] publicKeyCose = objectConverter.getCborConverter()
        .writeValueAsBytes(credentialData.getCOSEKey());
    long signatureCount = registrationData.getAttestationObject().getAuthenticatorData().getSignCount();

    Set<String> transports = collectTransports(registrationData, transportHints);
    boolean uvFlag = registrationData.getAttestationObject().getAuthenticatorData().isFlagUV();
    String attestationFormat = registrationData.getAttestationObject().getFormat();

    MfaFidoCredential credential = new MfaFidoCredential();
    credential.setCredentialId(credentialId);
    credential.setPublicKeyCose(publicKeyCose);
    credential.setSignatureCount(signatureCount);
    credential.setAttestationFormat(attestationFormat);
    credential.setTransports(transports);
    credential.setBackupEligible(request.backupEligible());
    credential.setBackupState(request.backupState());
    credential.setUserVerificationInitialized(uvFlag);

    method.addFidoCredential(credential);
    method.setPendingChallengeCiphertext(null);
    method.setPendingChallengeIv(null);
    method.setPendingChallengeExpiresAt(null);

    boolean wasActive = method.getStatus() == MfaStatus.ACTIVE;
    method.setStatus(MfaStatus.ACTIVE);
    method.setVerifiedAt(Instant.now());
    method.setLastVerifiedCounter(signatureCount);

    String credentialIdHash = tokenHash.hash(credentialId);
    method.addAuditEvent(audit(userId, method, "FIDO_CREDENTIAL_REGISTERED", actor,
        Map.of("credentialIdHash", credentialIdHash, "attestationFormat", attestationFormat)));

    methodRepository.save(method);
    auditEventRepository.flush();

    if (!wasActive) {
        outboxService.enqueueMfaStatusChanged(method);
    }

    log.info("Completed FIDO registration methodId={} credentialHash={} actorHash={}",
        method.getId(), credentialIdHash, hashIdentifier(actor));
    }
    @Transactional
    public MfaEnrollResponse enrol(String userId, MfaEnrollRequest request, String actor) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        return switch (request.methodType()) {
            case TOTP -> enrolTotp(userId, actor);
            case FIDO2 -> enrolFido(userId, request.fido(), actor);
        };
    }

    @Transactional
    public void verify(String userId, MfaVerifyRequest request, String actor) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(request, "request must not be null");

    MfaMethod method = methodRepository.findById(request.methodId())
        .orElseThrow(() -> new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
            "MFA method not found"));

    if (!Objects.equals(method.getUserId(), userId)) {
        throw new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
            "MFA method not found for user");
    }

    if (method.getType() != MfaMethodType.TOTP) {
        throw new MfaOperationException(MfaErrorCode.METHOD_UNSUPPORTED,
            "This verification endpoint supports only TOTP methods");
    }

    if (method.getStatus() == MfaStatus.DISABLED) {
            throw new MfaOperationException(MfaErrorCode.METHOD_DISABLED,
                    "MFA method has been disabled, enrol again");
        }

        String secret = secretCrypto.decryptToString(method.getSecretCiphertext(), method.getSecretIv());
        TotpVerificationResult result = totpService.verifyCode(secret, request.otp(), Instant.now());
        if (!result.valid()) {
            method.addAuditEvent(audit(userId, method, "VERIFICATION_FAILED", actor,
                    Map.of("reason", "INVALID_OTP")));
            methodRepository.save(method);
            recordMfaFailure(method.getType(), "invalid_otp");
            throw new MfaOperationException(MfaErrorCode.OTP_INVALID, "Invalid one-time passcode provided");
        }

        method.markActive(Instant.now(), result.counter());
        method.addAuditEvent(audit(userId, method, "VERIFICATION_SUCCEEDED", actor,
                Map.of("counter", result.counter())));
        methodRepository.save(method);
        outboxService.enqueueMfaStatusChanged(method);
        log.info("Verified MFA methodId={} userHash={} actorHash={}",
            method.getId(), hashIdentifier(userId), hashIdentifier(actor));
    }

    private String buildUserHandle(String userId, String methodId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(userId.getBytes(StandardCharsets.UTF_8));
            digest.update(":".getBytes(StandardCharsets.UTF_8));
            digest.update(methodId.getBytes(StandardCharsets.UTF_8));
            byte[] hashed = digest.digest();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }

    private byte[] requireActiveFidoChallenge(MfaMethod method) {
        if (method.getPendingChallengeCiphertext() == null || method.getPendingChallengeIv() == null) {
            throw new MfaOperationException(MfaErrorCode.CHALLENGE_NOT_FOUND,
                    "No active FIDO registration challenge for method");
        }
        Instant expiresAt = method.getPendingChallengeExpiresAt();
        if (expiresAt == null || Instant.now().isAfter(expiresAt)) {
            throw new MfaOperationException(MfaErrorCode.CHALLENGE_EXPIRED,
                    "FIDO registration challenge has expired");
        }
        return secretCrypto.decrypt(method.getPendingChallengeCiphertext(), method.getPendingChallengeIv());
    }

    private boolean isOriginAllowed(Origin origin) {
        if (origin == null) {
            return false;
        }
        for (String configuredOrigin : fidoProperties.allowedOrigins()) {
            try {
                if (Origin.create(configuredOrigin).equals(origin)) {
                    return true;
                }
            } catch (IllegalArgumentException ex) {
                log.warn("Ignoring invalid FIDO origin configuration '{}': {}", configuredOrigin, ex.getMessage());
            }
        }
        return false;
    }

    private Set<String> collectTransports(RegistrationData registrationData, Set<String> requestTransports) {
        Set<String> transports = new LinkedHashSet<>();
        if (registrationData.getTransports() != null) {
            registrationData.getTransports().stream()
                    .map(AuthenticatorTransport::getValue)
                    .forEach(transports::add);
        }
        if (requestTransports != null && !requestTransports.isEmpty()) {
            transports.addAll(requestTransports);
        }
        return transports;
    }

    @Transactional
    public void disable(String requesterUserId, String methodId, String actor, boolean adminOverride) {
        Objects.requireNonNull(requesterUserId, "requesterUserId must not be null");
        Objects.requireNonNull(methodId, "methodId must not be null");

        MfaMethod method = methodRepository.findById(methodId)
                .orElseThrow(() -> new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
                        "MFA method not found"));

        if (!Objects.equals(method.getUserId(), requesterUserId) && !adminOverride) {
            throw new MfaOperationException(MfaErrorCode.METHOD_NOT_FOUND,
                    "MFA method not found for user");
        }

        if (method.getStatus() == MfaStatus.DISABLED) {
            return;
        }

        method.disable(Instant.now());
        method.addAuditEvent(audit(method.getUserId(), method, "METHOD_DISABLED", actor,
                Map.of("adminOverride", adminOverride)));
        methodRepository.save(method);
        outboxService.enqueueMfaStatusChanged(method);
        log.info("Disabled MFA methodId={} userHash={} adminOverride={}",
            method.getId(), hashIdentifier(method.getUserId()), adminOverride);
    }

    private MfaAuditEvent audit(String userId, MfaMethod method, String action, String actor,
            Map<String, Object> details) {
        MfaAuditEvent event = new MfaAuditEvent();
        event.setUserId(userId);
        event.setMethod(method);
        event.setAction(action);
        event.setActor(actor);
        event.setDetails(details == null ? Map.of() : new HashMap<>(details));
        event.setOccurredAt(Instant.now());
        return event;
    }

    private String hashIdentifier(String value) {
        return value == null ? "" : tokenHash.hash(value);
    }

    private void recordMfaFailure(MfaMethodType type, String reason) {
        meterRegistry.counter("auth.mfa.failure.rate", "method", type.name(), "reason", reason).increment();
    }
}
