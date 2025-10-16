package com.skishop.platform.usermanagement.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfileConsent;
import com.skishop.platform.usermanagement.domain.model.ProfileConsentType;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileConsentRepository;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ProfileConsentService {

    private final ProfileConsentRepository consentRepository;
    private final ProfileAuditRepository auditRepository;
    private final AuditHashService auditHashService;

    public ProfileConsentService(
            ProfileConsentRepository consentRepository,
            ProfileAuditRepository auditRepository,
            AuditHashService auditHashService) {
        this.consentRepository = consentRepository;
        this.auditRepository = auditRepository;
        this.auditHashService = auditHashService;
    }

    @Transactional
    public void syncMarketingConsent(Profile profile, boolean marketingOptIn, String actorId, String source, String correlationId, String traceId) {
        Optional<ProfileConsent> latest = consentRepository.findFirstByProfileIdAndTypeOrderByUpdatedAtDesc(
                profile.getId(), ProfileConsentType.MARKETING_EMAIL);

        if (latest.isPresent() && latest.get().isGranted() == marketingOptIn) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now();
        ProfileConsent consent = new ProfileConsent(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfileConsentType.MARKETING_EMAIL,
                marketingOptIn,
                marketingOptIn ? now : null,
                marketingOptIn ? actorId : null,
                source);

        if (!marketingOptIn) {
            consent.revoke(now, actorId);
        }

        ProfileConsent saved = consentRepository.save(consent);

        String beforeHash = latest
                .map(existing -> auditHashService.hashValues(
                        existing.getType().name(),
                        Boolean.toString(existing.isGranted()),
                        existing.getGrantedAt() != null ? existing.getGrantedAt().toString() : null,
                        existing.getRevokedAt() != null ? existing.getRevokedAt().toString() : null))
                .orElse(null);
        String afterHash = auditHashService.hashValues(
                saved.getType().name(),
                Boolean.toString(saved.isGranted()),
                saved.getGrantedAt() != null ? saved.getGrantedAt().toString() : null,
                saved.getRevokedAt() != null ? saved.getRevokedAt().toString() : null);

        ProfileAuditAction action = marketingOptIn
                ? ProfileAuditAction.PROFILE_CONSENT_GRANTED
                : ProfileAuditAction.PROFILE_CONSENT_REVOKED;
        ProfileAudit audit = new ProfileAudit(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                action,
                "marketingOptIn",
                beforeHash,
                afterHash,
                now,
                correlationId,
                traceId);
        auditRepository.save(audit);
    }
}
