package com.skishop.platform.usermanagement.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.event.ProfileContactBounceRecordedEvent;
import com.skishop.platform.usermanagement.config.ContactBounceProperties;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfileContact;
import com.skishop.platform.usermanagement.domain.model.ProfileContactChannel;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileContactRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContactBounceApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ContactBounceApplicationService.class);

    private final ProfileRepository profileRepository;
    private final ProfileContactRepository contactRepository;
    private final ProfileAuditRepository auditRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventFactory outboxEventFactory;
    private final AuditHashService auditHashService;
    private final ProfileConsentService profileConsentService;
    private final ContactBounceProperties properties;
    private final Counter handledCounter;
    private final Counter skippedCounter;

    public ContactBounceApplicationService(
            ProfileRepository profileRepository,
            ProfileContactRepository contactRepository,
            ProfileAuditRepository auditRepository,
            OutboxEventRepository outboxEventRepository,
            OutboxEventFactory outboxEventFactory,
            AuditHashService auditHashService,
            ProfileConsentService profileConsentService,
            ContactBounceProperties properties,
            MeterRegistry meterRegistry) {
        this.profileRepository = profileRepository;
        this.contactRepository = contactRepository;
        this.auditRepository = auditRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventFactory = outboxEventFactory;
        this.auditHashService = auditHashService;
        this.profileConsentService = profileConsentService;
        this.properties = properties;
        this.handledCounter = meterRegistry.counter("user.contact.bounce.handled");
        this.skippedCounter = meterRegistry.counter("user.contact.bounce.skipped");
    }

    @Transactional
    public void handleBounce(ContactChannelBouncedMessage message) {
        Profile profile = profileRepository
                .findById(message.profileId())
                .orElseThrow(() -> new ProfileNotFoundException(message.profileId()));

        Optional<ProfileContact> contactOptional = contactRepository.findByProfileIdAndChannelType(
                profile.getId(), message.channelType());
        if (contactOptional.isEmpty()) {
            log.warn(
                    "Received bounce for profile {} channel {} but contact not found",
                    profile.getId(),
                    message.channelType());
            skippedCounter.increment();
            return;
        }

        ProfileContact contact = contactOptional.get();
        boolean wasVerificationRequired = contact.isVerificationRequired();
        OffsetDateTime previousBounceAt = contact.getBounceAt();
        String previousBounceReason = contact.getBounceReason();
        OffsetDateTime previousVerifiedAt = contact.getVerifiedAt();
        OffsetDateTime occurredAt = message.occurredAt() != null ? message.occurredAt() : OffsetDateTime.now();
        OffsetDateTime reverifyAfter = occurredAt.plus(properties.getReverifyDelay());
        contact.markBounced(message.reason(), occurredAt, reverifyAfter);
        contactRepository.save(contact);

        boolean marketingWasOptIn = profile.isMarketingOptIn();
        profile.setMarketingOptIn(false);
        Profile savedProfile = profileRepository.save(profile);

        if (marketingWasOptIn) {
            profileConsentService.syncMarketingConsent(
                    savedProfile,
                    false,
                    message.actorId(),
                    message.source(),
                    message.correlationId(),
                    message.traceId());
        }

        recordAudit(
                savedProfile,
                contact,
                marketingWasOptIn,
                message,
                occurredAt,
                reverifyAfter,
                wasVerificationRequired,
                previousBounceAt,
                previousBounceReason,
                previousVerifiedAt);
        publishEvent(savedProfile, contact, message, occurredAt, reverifyAfter);

        handledCounter.increment();
    }

    private void recordAudit(
            Profile profile,
            ProfileContact contact,
            boolean marketingWasOptIn,
            ContactChannelBouncedMessage message,
            OffsetDateTime occurredAt,
            OffsetDateTime reverifyAfter,
            boolean wasVerificationRequired,
            OffsetDateTime previousBounceAt,
            String previousBounceReason,
            OffsetDateTime previousVerifiedAt) {
        String beforeHash = auditHashService.hashValues(
                contact.getChannelType().name(),
                Boolean.toString(!wasVerificationRequired),
                previousVerifiedAt != null ? previousVerifiedAt.toString() : null,
                previousBounceAt != null ? previousBounceAt.toString() : null,
                previousBounceReason);
        String afterHash = auditHashService.hashValues(
                contact.getChannelType().name(),
                "false",
                contact.getVerifiedAt() != null ? contact.getVerifiedAt().toString() : null,
                occurredAt.toString(),
                reverifyAfter != null ? reverifyAfter.toString() : null,
                message.reason());

        ProfileAudit audit = new ProfileAudit(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfileAuditAction.PROFILE_CONTACT_BOUNCED,
                contact.getChannelType().name().toLowerCase(Locale.ROOT),
                beforeHash,
                afterHash,
                occurredAt,
                message.correlationId(),
                message.traceId());
        auditRepository.save(audit);

        if (marketingWasOptIn) {
            String marketingBefore = auditHashService.hashValues("marketingOptIn", "true");
            String marketingAfter = auditHashService.hashValues("marketingOptIn", "false");
            ProfileAudit marketingAudit = new ProfileAudit(
                    UlidCreator.getMonotonicUlid().toString(),
                    profile,
                    ProfileAuditAction.PROFILE_CONSENT_REVOKED,
                    "marketingOptIn",
                    marketingBefore,
                    marketingAfter,
                    occurredAt,
                    message.correlationId(),
                    message.traceId());
            auditRepository.save(marketingAudit);
        }
    }

    private void publishEvent(
            Profile profile,
            ProfileContact contact,
            ContactChannelBouncedMessage message,
            OffsetDateTime occurredAt,
            OffsetDateTime reverifyAfter) {
        ProfileContactBounceRecordedEvent payload = new ProfileContactBounceRecordedEvent(
                profile.getId(),
                contact.getId(),
                contact.getChannelType().name(),
                auditHashService.hashValues(contact.getChannelValue()),
                message.reason(),
                occurredAt,
                contact.isVerificationRequired(),
                reverifyAfter);
        outboxEventRepository.save(outboxEventFactory.create(
                "Profile",
                profile.getId(),
                "User.Contact.BounceRecorded",
                payload,
                occurredAt,
                message.correlationId(),
                message.traceId()));
    }

    public record ContactChannelBouncedMessage(
            String profileId,
            ProfileContactChannel channelType,
            String reason,
            OffsetDateTime occurredAt,
            String source,
            String actorId,
            String correlationId,
            String traceId) {}
}
