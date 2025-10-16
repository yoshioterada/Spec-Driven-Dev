package com.skishop.platform.usermanagement.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.AuditHashService.ProfileSnapshot;
import com.skishop.platform.usermanagement.application.event.ProfileAnonymizedEvent;
import com.skishop.platform.usermanagement.config.PrivacyBatchProperties;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileAnonymizationBackup;
import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfileContact;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfilePreference;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAnonymizationBackupRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileContactRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfilePreferenceRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ProfileAnonymizationService {

    private static final Locale DEFAULT_LOCALE = Locale.ENGLISH;

    private final ProfileRepository profileRepository;
        private final ProfilePreferenceRepository preferenceRepository;
        private final ProfileContactRepository contactRepository;
        private final ProfileAuditRepository auditRepository;
        private final ProfileAnonymizationBackupRepository backupRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventFactory outboxEventFactory;
    private final AuditHashService auditHashService;
    private final ProfileConsentService profileConsentService;
        private final ObjectMapper objectMapper;
        private final PrivacyBatchProperties batchProperties;
        private final MeterRegistry meterRegistry;
        private final Timer anonymizationTimer;
        private final Counter backupCreatedCounter;
        private final AtomicInteger activeBackupGauge;

    public ProfileAnonymizationService(
            ProfileRepository profileRepository,
            ProfilePreferenceRepository preferenceRepository,
            ProfileContactRepository contactRepository,
            ProfileAuditRepository auditRepository,
                        ProfileAnonymizationBackupRepository backupRepository,
            OutboxEventRepository outboxEventRepository,
            OutboxEventFactory outboxEventFactory,
            AuditHashService auditHashService,
                        ProfileConsentService profileConsentService,
                        ObjectMapper objectMapper,
                        PrivacyBatchProperties batchProperties,
                        MeterRegistry meterRegistry) {
        this.profileRepository = profileRepository;
        this.preferenceRepository = preferenceRepository;
        this.contactRepository = contactRepository;
        this.auditRepository = auditRepository;
                this.backupRepository = backupRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventFactory = outboxEventFactory;
        this.auditHashService = auditHashService;
        this.profileConsentService = profileConsentService;
                this.objectMapper = objectMapper;
                this.batchProperties = batchProperties;
                this.meterRegistry = meterRegistry;
                this.anonymizationTimer = meterRegistry.timer("user.anonymization.profile.duration");
                this.backupCreatedCounter = meterRegistry.counter("user.anonymization.backup.created");
                        AtomicInteger gauge = new AtomicInteger(0);
                        AtomicInteger registeredGauge = meterRegistry.gauge("user.anonymization.backup.active", gauge);
                        this.activeBackupGauge = registeredGauge != null ? registeredGauge : gauge;
    }

    @Transactional
    public void anonymize(ProfileDeletionRequest request, String batchId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            Profile profile = request.getProfile();
            ProfileSnapshot beforeSnapshot = new ProfileSnapshot(
                    profile.getFirstName(),
                    profile.getLastName(),
                    profile.getEmail(),
                    profile.getLocale(),
                    profile.isMarketingOptIn());

            String hash = auditHashService.hashValues(profile.getId());
            String suffix = hash.substring(0, Math.min(hash.length(), 16));
            String anonymizedEmail = "anonymized-" + suffix + "@privacy.invalid";

            List<ProfileContact> contacts = contactRepository.findByProfileId(profile.getId());
            List<ProfilePreference> preferences = preferenceRepository.findByProfileIdOrderByKeyAsc(profile.getId());
            createBackupSnapshot(profile, contacts, preferences, request, batchId);

            profile.applyAnonymizedValues("Anonymized", suffix, anonymizedEmail, DEFAULT_LOCALE);
            profile.markAnonymized(batchId);
            profileRepository.save(profile);

            for (ProfileContact contact : contacts) {
                contact.anonymize("anonymized-" + suffix);
            }
            contactRepository.saveAll(contacts);

            if (!preferences.isEmpty()) {
                preferenceRepository.deleteAll(preferences);
            }

            profileConsentService.syncMarketingConsent(
                    profile,
                    false,
                    "privacy-job",
                    "privacy-batch",
                    null,
                    null);

            ProfileSnapshot afterSnapshot = new ProfileSnapshot(
                    profile.getFirstName(),
                    profile.getLastName(),
                    profile.getEmail(),
                    profile.getLocale(),
                    profile.isMarketingOptIn());

            ProfileAudit audit = new ProfileAudit(
                    UlidCreator.getMonotonicUlid().toString(),
                    profile,
                    ProfileAuditAction.PROFILE_ANONYMIZED,
                    null,
                    auditHashService.hashProfileSnapshot(beforeSnapshot),
                    auditHashService.hashProfileSnapshot(afterSnapshot),
                    OffsetDateTime.now(),
                    null,
                    null);
            auditRepository.save(audit);

            ProfileAnonymizedEvent eventPayload = new ProfileAnonymizedEvent(
                    auditHashService.hashValues(profile.getId()),
                    profile.getAnonymizedAt(),
                    batchId);
            outboxEventRepository.save(outboxEventFactory.create(
                    "Profile",
                    profile.getId(),
                    "User.Profile.Anonymized",
                    eventPayload,
                    profile.getAnonymizedAt(),
                    null,
                    null));

            request.markCompleted();
        } finally {
            sample.stop(anonymizationTimer);
        }
    }

    private void createBackupSnapshot(
            Profile profile,
            List<ProfileContact> contacts,
            List<ProfilePreference> preferences,
            ProfileDeletionRequest request,
            String batchId) {
        String backupId = UlidCreator.getMonotonicUlid().toString();
        String backupCode = UlidCreator.getUlid().toLowerCase();
        OffsetDateTime expiresAt = OffsetDateTime.now().plus(batchProperties.getBackupRetention());

        BackupPayload payload = new BackupPayload(
                profile.getId(),
                profile.getFirstName(),
                profile.getLastName(),
                profile.getEmail(),
                profile.getLocale().toLanguageTag(),
                profile.isMarketingOptIn(),
                contacts.stream()
                        .map(contact -> new ContactSnapshot(
                                contact.getChannelType().name(),
                                contact.getChannelValue(),
                                contact.isPrimary(),
                                contact.getVerifiedAt()))
                        .collect(Collectors.toList()),
                preferences.stream()
                        .map(pref -> new PreferenceSnapshot(
                                pref.getKey().name(),
                                pref.getValue(),
                                pref.getSource()))
                        .collect(Collectors.toList()),
                request.getRequestedBy(),
                request.getReason());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize anonymization backup payload", ex);
        }

                ProfileAnonymizationBackup backup = new ProfileAnonymizationBackup(
                                backupId, profile.getId(), batchId, backupCode, payloadJson, expiresAt);
        backupRepository.save(backup);
                backupCreatedCounter.increment();
                updateActiveBackupGauge();
        request.assignBackupCode(backupCode);
    }

        private void updateActiveBackupGauge() {
                if (activeBackupGauge != null) {
                        long active = backupRepository.countByExpiresAtAfter(OffsetDateTime.now());
                        activeBackupGauge.set(Math.toIntExact(Math.min(active, Integer.MAX_VALUE)));
                }
        }

    private record BackupPayload(
            String profileId,
            String firstName,
            String lastName,
            String email,
            String locale,
            boolean marketingOptIn,
            List<ContactSnapshot> contacts,
            List<PreferenceSnapshot> preferences,
            String requestedBy,
            String reason) {}

    private record ContactSnapshot(String channelType, String channelValue, boolean primary, OffsetDateTime verifiedAt) {}

    private record PreferenceSnapshot(String key, String value, String source) {}
}
