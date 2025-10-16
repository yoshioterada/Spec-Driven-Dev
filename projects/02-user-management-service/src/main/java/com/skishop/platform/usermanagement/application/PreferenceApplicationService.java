package com.skishop.platform.usermanagement.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.event.ProfilePreferenceUpdatedEvent;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfilePreference;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceClassification;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfilePreferenceRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class PreferenceApplicationService {

    private final ProfileRepository profileRepository;
    private final ProfilePreferenceRepository preferenceRepository;
    private final ProfileAuditRepository auditRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventFactory outboxEventFactory;
    private final AuditHashService auditHashService;
    private final PreferenceRateLimiter rateLimiter;
    private final PreferenceIdempotencyService preferenceIdempotencyService;

    public PreferenceApplicationService(
            ProfileRepository profileRepository,
            ProfilePreferenceRepository preferenceRepository,
            ProfileAuditRepository auditRepository,
            OutboxEventRepository outboxEventRepository,
            OutboxEventFactory outboxEventFactory,
            AuditHashService auditHashService,
            PreferenceRateLimiter rateLimiter,
            PreferenceIdempotencyService preferenceIdempotencyService) {
        this.profileRepository = profileRepository;
        this.preferenceRepository = preferenceRepository;
        this.auditRepository = auditRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventFactory = outboxEventFactory;
        this.auditHashService = auditHashService;
        this.rateLimiter = rateLimiter;
        this.preferenceIdempotencyService = preferenceIdempotencyService;
    }

    @Transactional
    public PreferenceOperationResult upsert(String profileId, UpsertPreferenceCommand command) {
        Profile profile = profileRepository
                .findById(profileId)
                .orElseThrow(() -> new ProfileNotFoundException(profileId));

        ProfilePreferenceKey key = command.key();
        ProfilePreferenceClassification classification = resolveClassification(command);
        String value = sanitizePreferenceValue(command.value(), key);

    ProfilePreference existing = preferenceRepository
        .findByProfileIdAndKey(profileId, key)
        .orElse(null);

        ProfilePreference preference;
        boolean created;
        if (existing == null) {
            rateLimiter.ensureAllowed(profileId, key, command.actorId(), command.source());
            preference = new ProfilePreference(
                    UlidCreator.getMonotonicUlid().toString(),
                    profile,
                    key,
                    value,
                    command.source(),
                    classification);
            created = true;
        } else {
            preference = existing;
            created = false;
            if (!existing.getValue().equals(value) || existing.getClassification() != classification) {
                rateLimiter.ensureAllowed(profileId, key, command.actorId(), command.source());
                preference.updateValue(value, command.source());
                preference.updateClassification(classification);
            } else {
                return new PreferenceOperationResult(existing, false);
            }
        }

        ProfilePreference persisted = preferenceRepository.save(preference);

        recordPreferenceAudit(profile, existing, persisted, command, created);
        publishPreferenceUpdatedEvent(
            profile,
            persisted,
            command.source(),
            command.actorId(),
            command.correlationId(),
            command.traceId(),
            false);

        return new PreferenceOperationResult(persisted, created);
    }

    @Transactional
    public PreferenceDeleteResult delete(String profileId, DeletePreferenceCommand command) {
        Profile profile = profileRepository
                .findById(profileId)
                .orElseThrow(() -> new ProfileNotFoundException(profileId));

        String keyHash = IdempotencyHasher.sha256(command.idempotencyKey().trim());
        String requestHash = IdempotencyHasher.sha256ForPreferenceDelete(
                profileId, command.key(), command.actorId(), command.source());

        return preferenceIdempotencyService
                .findDelete(keyHash, requestHash, profileId, command.key())
                .orElseGet(() -> executeDelete(profile, command, keyHash, requestHash));
    }

    private PreferenceDeleteResult executeDelete(
            Profile profile, DeletePreferenceCommand command, String keyHash, String requestHash) {
        ProfilePreference preference = preferenceRepository
                .findByProfileIdAndKey(profile.getId(), command.key())
                .orElse(null);

        if (preference == null) {
            runAfterCommit(() -> preferenceIdempotencyService.storeDelete(keyHash, requestHash, false));
            return new PreferenceDeleteResult(false, false);
        }

        rateLimiter.ensureAllowed(profile.getId(), command.key(), command.actorId(), command.source());
        preferenceRepository.delete(preference);

        String beforeHash = auditHashService.hashValues(
                command.key().name(),
                preference.getValue(),
                preference.getClassification() != null ? preference.getClassification().name() : null);
        ProfileAudit audit = new ProfileAudit(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfileAuditAction.PROFILE_PREFERENCE_UPDATED,
                command.key().name(),
                beforeHash,
                auditHashService.hashValues(command.key().name(), "removed"),
                OffsetDateTime.now(),
                command.correlationId(),
                command.traceId());
        auditRepository.save(audit);

        publishPreferenceUpdatedEvent(
            profile,
            preference,
            command.source(),
            command.actorId(),
            command.correlationId(),
            command.traceId(),
            true);

        runAfterCommit(() -> preferenceIdempotencyService.storeDelete(keyHash, requestHash, true));
        return new PreferenceDeleteResult(true, false);
    }

    @Transactional
    public List<ProfilePreference> list(String profileId) {
        profileRepository.findById(profileId).orElseThrow(() -> new ProfileNotFoundException(profileId));
        return preferenceRepository.findByProfileIdOrderByKeyAsc(profileId);
    }

    private void recordPreferenceAudit(
            Profile profile,
            ProfilePreference existing,
            ProfilePreference persisted,
            UpsertPreferenceCommand command,
            boolean created) {
        String beforeHash = existing == null
                ? null
                : auditHashService.hashValues(
                        existing.getKey().name(),
                        existing.getValue(),
                        existing.getClassification() != null ? existing.getClassification().name() : null);
        String afterHash = auditHashService.hashValues(
                persisted.getKey().name(),
                persisted.getValue(),
                persisted.getClassification() != null ? persisted.getClassification().name() : null);
        ProfileAudit audit = new ProfileAudit(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfileAuditAction.PROFILE_PREFERENCE_UPDATED,
                persisted.getKey().name(),
                beforeHash,
                afterHash,
                OffsetDateTime.now(),
                command.correlationId(),
                command.traceId());
        auditRepository.save(audit);
    }

    private void publishPreferenceUpdatedEvent(
        Profile profile,
        ProfilePreference preference,
        String source,
        String actorId,
        String correlationId,
        String traceId,
        boolean removed) {
        ProfilePreferenceUpdatedEvent eventPayload = new ProfilePreferenceUpdatedEvent(
            profile.getId(),
            preference.getKey().name(),
            removed ? null : preference.getValue(),
            preference.getClassification() != null ? preference.getClassification().name() : null,
            source,
            resolveEventTimestamp(preference, removed),
            removed);
        outboxEventRepository.save(outboxEventFactory.create(
            "Profile",
            profile.getId(),
            "User.Profile.PreferenceUpdated",
            eventPayload,
            eventPayload.updatedAt(),
            correlationId,
            traceId));
    }

    private ProfilePreferenceClassification resolveClassification(UpsertPreferenceCommand command) {
        if (command.classification() != null) {
            return command.classification();
        }
        return switch (command.key()) {
            case MARKETING_EMAIL -> ProfilePreferenceClassification.MARKETING;
            case TRANSACTIONAL_EMAIL -> ProfilePreferenceClassification.TRANSACTIONAL;
            case SMS_ALERTS -> ProfilePreferenceClassification.OPERATIONAL;
        };
    }

    private String sanitizePreferenceValue(String value, ProfilePreferenceKey key) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Preference value is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 256) {
            throw new IllegalArgumentException("Preference value exceeds maximum length");
        }
        if (key == ProfilePreferenceKey.MARKETING_EMAIL
                || key == ProfilePreferenceKey.TRANSACTIONAL_EMAIL) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        return trimmed;
    }

    private OffsetDateTime resolveEventTimestamp(ProfilePreference preference, boolean removed) {
        OffsetDateTime timestamp = preference.getUpdatedAt();
        if (removed || timestamp == null) {
            return OffsetDateTime.now();
        }
        return timestamp;
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
