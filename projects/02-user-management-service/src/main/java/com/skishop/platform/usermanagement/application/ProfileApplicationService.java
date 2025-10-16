package com.skishop.platform.usermanagement.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.AuditHashService.ProfileSnapshot;
import com.skishop.platform.usermanagement.application.event.ProfileCreatedEvent;
import com.skishop.platform.usermanagement.application.event.ProfileDeletionRequestedEvent;
import com.skishop.platform.usermanagement.application.event.ProfileUpdatedEvent;
import com.skishop.platform.usermanagement.domain.idempotency.ProfileCreationRequest;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import com.skishop.platform.usermanagement.domain.model.ProfileSessionProjection;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileCreationRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileSessionProjectionRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ProfileApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ProfileApplicationService.class);

    private final ProfileRepository profileRepository;
    private final ProfileCreationRequestRepository creationRequestRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventFactory outboxEventFactory;
    private final ProfileAuditRepository profileAuditRepository;
    private final AuditHashService auditHashService;
    private final ProfileConsentService profileConsentService;
    private final ProfileDeletionRequestRepository profileDeletionRequestRepository;
    private final ProfileSessionProjectionRepository sessionProjectionRepository;
    private final ProfileCacheService profileCacheService;
    private final MeterRegistry meterRegistry;
    private final Timer profileUpdateTimer;
    private final Counter profileUpdateFailureCounter;
    private final Counter profileCacheFallbackCounter;
    private final Retry profileReadRetry;
    private final CircuitBreaker profileReadCircuitBreaker;
    private final TransactionTemplate readOnlyTransactionTemplate;

    public ProfileApplicationService(
            ProfileRepository profileRepository,
            ProfileCreationRequestRepository creationRequestRepository,
            OutboxEventRepository outboxEventRepository,
            OutboxEventFactory outboxEventFactory,
            ProfileAuditRepository profileAuditRepository,
            AuditHashService auditHashService,
            ProfileConsentService profileConsentService,
            ProfileDeletionRequestRepository profileDeletionRequestRepository,
            ProfileSessionProjectionRepository sessionProjectionRepository,
            ProfileCacheService profileCacheService,
            MeterRegistry meterRegistry,
            RetryRegistry retryRegistry,
            CircuitBreakerRegistry circuitBreakerRegistry,
            PlatformTransactionManager transactionManager) {
        this.profileRepository = profileRepository;
        this.creationRequestRepository = creationRequestRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventFactory = outboxEventFactory;
        this.profileAuditRepository = profileAuditRepository;
        this.auditHashService = auditHashService;
        this.profileConsentService = profileConsentService;
        this.profileDeletionRequestRepository = profileDeletionRequestRepository;
        this.sessionProjectionRepository = sessionProjectionRepository;
        this.profileCacheService = profileCacheService;
        this.meterRegistry = meterRegistry;
        this.profileUpdateTimer = meterRegistry.timer("user.profile.update.latency");
        this.profileUpdateFailureCounter = meterRegistry.counter("user.profile.update.failures");
        this.profileCacheFallbackCounter = meterRegistry.counter("user.profile.cache.events", "event", "fallback");
        this.profileReadRetry = retryRegistry.retry("profile-read");
        this.profileReadCircuitBreaker = circuitBreakerRegistry.circuitBreaker("profile-read");
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.readOnlyTransactionTemplate = template;
    }

    @Transactional
    public ProfileCreationResult createProfile(String idempotencyKey, CreateProfileCommand command) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }

        Objects.requireNonNull(command);

        String keyHash = IdempotencyHasher.sha256(idempotencyKey.trim());
        return creationRequestRepository
                .findById(keyHash)
                .map(request -> {
                    Profile profile = request.getProfile();
                    profileCacheService.store(ProfileView.from(profile, resolveLastAuthenticatedAt(profile.getId())));
                    return new ProfileCreationResult(profile, true);
                })
                .orElseGet(() -> createNewProfile(keyHash, command));
    }

    private ProfileCreationResult createNewProfile(String keyHash, CreateProfileCommand command) {
        Locale locale = command.locale();
        Profile profile = new Profile(
                UlidCreator.getMonotonicUlid().toString(),
                command.firstName(),
                command.lastName(),
                command.email(),
                locale,
                command.marketingOptIn());

        String requestHash = IdempotencyHasher.sha256ForProfilePayload(
                command.firstName(), command.lastName(), command.email(), locale, command.marketingOptIn());

        profileRepository
                .findByEmail(profile.getEmail())
                .ifPresent(existing -> {
                    throw new ProfileAlreadyExistsException(existing.getId(), existing.getEmail());
                });

        try {
            Profile saved = profileRepository.save(profile);
            creationRequestRepository.save(new ProfileCreationRequest(keyHash, saved, requestHash));
            ensureProjectionExists(saved.getId());
            profileCacheService.store(ProfileView.from(saved, null));
            publishProfileCreated(saved, command.correlationId(), command.traceId());
            recordProfileAudit(
                    saved,
                    ProfileAuditAction.PROFILE_CREATED,
                    List.of("firstName", "lastName", "email", "locale", "marketingOptIn"),
                    null,
                    auditHashService.hashProfileSnapshot(toSnapshot(saved)),
                    command.correlationId(),
                    command.traceId());
            profileConsentService.syncMarketingConsent(
                    saved,
                    command.marketingOptIn(),
                    determineActor(command.correlationId(), command.traceId()),
                    "profile-api",
                    command.correlationId(),
                    command.traceId());
            return new ProfileCreationResult(saved, false);
        } catch (DataIntegrityViolationException ex) {
            throw new ProfileAlreadyExistsException(profile.getId(), profile.getEmail(), ex);
        }
    }

    @Transactional
    public ProfileView updateProfile(String profileId, long expectedVersion, UpdateProfileCommand command) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            Profile profile = profileRepository
                    .findById(profileId)
                    .orElseThrow(() -> new ProfileNotFoundException(profileId));

            if (profile.getVersion() != expectedVersion) {
                throw new ProfileVersionMismatchException(profileId, expectedVersion, profile.getVersion());
            }

            if (!profile.getEmail().equalsIgnoreCase(command.email())) {
                profileRepository
                        .findByEmail(command.email().toLowerCase(Locale.ROOT))
                        .ifPresent(existing -> {
                            if (!existing.getId().equals(profile.getId())) {
                                throw new ProfileAlreadyExistsException(existing.getId(), existing.getEmail());
                            }
                        });
            }

            String previousFirstName = profile.getFirstName();
            String previousLastName = profile.getLastName();
            String previousEmail = profile.getEmail();
            Locale previousLocale = profile.getLocale();
            boolean previousMarketingOptIn = profile.isMarketingOptIn();

            profile.setFirstName(command.firstName());
            profile.setLastName(command.lastName());
            profile.setEmail(command.email());
            profile.setLocale(command.locale());
            profile.setMarketingOptIn(command.marketingOptIn());

            Profile updated = profileRepository.save(profile);
            ProfileChangeDetails changeDetails = calculateChanges(
                    updated,
                    previousFirstName,
                    previousLastName,
                    previousEmail,
                    previousLocale,
                    previousMarketingOptIn);

            if (!changeDetails.changedFields().isEmpty()) {
                publishProfileUpdated(updated, changeDetails, command.correlationId(), command.traceId());
                recordProfileAudit(
                        updated,
                        ProfileAuditAction.PROFILE_UPDATED,
                        changeDetails.changedFields(),
                        auditHashService.hashProfileSnapshot(new ProfileSnapshot(
                                previousFirstName, previousLastName, previousEmail, previousLocale, previousMarketingOptIn)),
                        auditHashService.hashProfileSnapshot(toSnapshot(updated)),
                        command.correlationId(),
                        command.traceId());

                if (changeDetails.marketingOptInChanged()) {
                    profileConsentService.syncMarketingConsent(
                            updated,
                            command.marketingOptIn(),
                            determineActor(command.correlationId(), command.traceId()),
                            "profile-api",
                            command.correlationId(),
                            command.traceId());
                }
            }

            ProfileView view = ProfileView.from(updated, resolveLastAuthenticatedAt(profileId));
            profileCacheService.store(view);
            sample.stop(profileUpdateTimer);
            return view;
        } catch (RuntimeException ex) {
            profileUpdateFailureCounter.increment();
            sample.stop(profileUpdateTimer);
            throw ex;
        }
    }

    @Transactional
    public void requestProfileDeletion(String profileId, String idempotencyKey, RequestProfileDeletionCommand command) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }

        Profile profile = profileRepository
                .findById(profileId)
                .orElseThrow(() -> new ProfileNotFoundException(profileId));

        if (profile.isAnonymized()) {
            return;
        }

        List<ProfileDeletionStatus> pendingStatuses = List.of(
                ProfileDeletionStatus.REQUESTED, ProfileDeletionStatus.PROCESSING);
        if (profileDeletionRequestRepository
                .findByProfileIdAndStatusIn(profileId, pendingStatuses)
                .isPresent()) {
            return;
        }

        boolean wasDeleted = profile.isDeleted();
        profile.markDeleted(command.reason());
        profileRepository.save(profile);

        ProfileDeletionRequest deletionRequest = new ProfileDeletionRequest(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                command.requestedBy(),
                command.reason());
        profileDeletionRequestRepository.save(deletionRequest);
        profileCacheService.evict(profileId);

        String beforeHash = wasDeleted ? auditHashService.hashValues("deleted", "true") : null;
        String afterHash = auditHashService.hashValues("deleted", "true");
        recordProfileAudit(
                profile,
                ProfileAuditAction.PROFILE_DELETION_REQUESTED,
                List.of("deleted"),
                beforeHash,
                afterHash,
                command.correlationId(),
                command.traceId());

        publishProfileDeletionRequested(
                profile,
                deletionRequest,
                command.correlationId(),
                command.traceId());
    }

    public ProfileView getProfile(String profileId) {
        Supplier<ProfileView> baseSupplier = () -> readOnlyTransactionTemplate.execute(status -> {
            Profile profile = profileRepository
                    .findById(profileId)
                    .orElseThrow(() -> new ProfileNotFoundException(profileId));

            ProfileView view = ProfileView.from(profile, resolveLastAuthenticatedAt(profileId));
            profileCacheService.store(view);
            return view;
        });

        Supplier<ProfileView> retryingSupplier = Retry.decorateSupplier(profileReadRetry, baseSupplier);
        Supplier<ProfileView> resilientSupplier = CircuitBreaker.decorateSupplier(profileReadCircuitBreaker, retryingSupplier);

        try {
            return resilientSupplier.get();
        } catch (CallNotPermittedException ex) {
            return fallbackFromCache(profileId, ex);
        } catch (RuntimeException ex) {
            if (isDataAccessFailure(ex)) {
                return fallbackFromCache(profileId, ex);
            }
            throw ex;
        }
    }

    private ProfileView fallbackFromCache(String profileId, RuntimeException rootCause) {
        return profileCacheService.retrieve(profileId)
                .map(view -> {
                    profileCacheFallbackCounter.increment();
                    return view;
                })
                .orElseThrow(() -> rootCause);
    }

    private boolean isDataAccessFailure(Throwable throwable) {
        if (throwable instanceof DataAccessException) {
            return true;
        }
        Throwable cause = throwable.getCause();
        return cause != null && isDataAccessFailure(cause);
    }

    private void publishProfileCreated(Profile profile, String correlationId, String traceId) {
        ProfileCreatedEvent eventPayload = new ProfileCreatedEvent(
                profile.getId(),
                profile.getLocale().toLanguageTag(),
                profile.isMarketingOptIn(),
                profile.getCreatedAt(),
                profile.getVersion());
        outboxEventRepository.save(outboxEventFactory.create(
                "Profile",
                profile.getId(),
                "User.Profile.Created",
                eventPayload,
                profile.getCreatedAt(),
                correlationId,
                traceId));
    }

    private void publishProfileUpdated(
            Profile profile, ProfileChangeDetails changeDetails, String correlationId, String traceId) {
        ProfileUpdatedEvent eventPayload = new ProfileUpdatedEvent(
                profile.getId(),
                profile.getUpdatedAt(),
                profile.getVersion(),
                changeDetails.changedFields(),
                changeDetails.localeChanged() ? profile.getLocale().toLanguageTag() : null,
                changeDetails.marketingOptInChanged() ? profile.isMarketingOptIn() : null);

        OffsetDateTime occurredAt = profile.getUpdatedAt() != null ? profile.getUpdatedAt() : OffsetDateTime.now();
        outboxEventRepository.save(outboxEventFactory.create(
                "Profile",
                profile.getId(),
                "User.Profile.Updated",
                eventPayload,
                occurredAt,
                correlationId,
                traceId));
    }

    private ProfileChangeDetails calculateChanges(
            Profile profile,
            String previousFirstName,
            String previousLastName,
            String previousEmail,
            Locale previousLocale,
            boolean previousMarketingOptIn) {
        List<String> changedFields = new ArrayList<>(5);

        if (!previousFirstName.equals(profile.getFirstName())) {
            changedFields.add("firstName");
        }
        if (!previousLastName.equals(profile.getLastName())) {
            changedFields.add("lastName");
        }
        if (!previousEmail.equalsIgnoreCase(profile.getEmail())) {
            changedFields.add("email");
        }
        boolean localeChanged = !previousLocale.equals(profile.getLocale());
        if (localeChanged) {
            changedFields.add("locale");
        }
        boolean marketingChanged = previousMarketingOptIn != profile.isMarketingOptIn();
        if (marketingChanged) {
            changedFields.add("marketingOptIn");
        }

        return new ProfileChangeDetails(List.copyOf(changedFields), localeChanged, marketingChanged);
    }

    private OffsetDateTime resolveLastAuthenticatedAt(String profileId) {
        try {
            return sessionProjectionRepository.findById(profileId)
                    .map(ProfileSessionProjection::getLastAuthenticatedAt)
                    .orElse(null);
        } catch (DataAccessException ex) {
            log.debug("Unable to resolve last authentication timestamp for profile {}", profileId, ex);
            return null;
        }
    }

    private void ensureProjectionExists(String profileId) {
        try {
            if (!sessionProjectionRepository.existsById(profileId)) {
                sessionProjectionRepository.save(new ProfileSessionProjection(profileId));
            }
        } catch (DataAccessException ex) {
            log.warn("Failed to initialise session projection for profile {}", profileId, ex);
        }
    }

    private void recordProfileAudit(
            Profile profile,
            ProfileAuditAction action,
            List<String> changedFields,
            String beforeHash,
            String afterHash,
            String correlationId,
            String traceId) {
        ProfileAudit audit = new ProfileAudit(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                action,
                changedFields == null || changedFields.isEmpty() ? null : String.join(",", changedFields),
                beforeHash,
                afterHash,
                profile.getUpdatedAt() != null ? profile.getUpdatedAt() : profile.getCreatedAt(),
                correlationId,
                traceId);
        profileAuditRepository.save(audit);
    }

    private void publishProfileDeletionRequested(
            Profile profile,
            ProfileDeletionRequest deletionRequest,
            String correlationId,
            String traceId) {
        ProfileDeletionRequestedEvent eventPayload = new ProfileDeletionRequestedEvent(
                profile.getId(),
                deletionRequest.getRequestedBy(),
                deletionRequest.getReason(),
                deletionRequest.getRequestedAt());
        outboxEventRepository.save(outboxEventFactory.create(
                "Profile",
                profile.getId(),
                "User.Profile.DeletionRequested",
                eventPayload,
                deletionRequest.getRequestedAt(),
                correlationId,
                traceId));
    }

    private static ProfileSnapshot toSnapshot(Profile profile) {
        return new ProfileSnapshot(
                profile.getFirstName(),
                profile.getLastName(),
                profile.getEmail(),
                profile.getLocale(),
                profile.isMarketingOptIn());
    }

    private static String determineActor(String correlationId, String traceId) {
        if (correlationId != null && !correlationId.isBlank()) {
            return correlationId;
        }
        if (traceId != null && !traceId.isBlank()) {
            return traceId;
        }
        return "system";
    }

    private record ProfileChangeDetails(List<String> changedFields, boolean localeChanged, boolean marketingOptInChanged) {}
}
