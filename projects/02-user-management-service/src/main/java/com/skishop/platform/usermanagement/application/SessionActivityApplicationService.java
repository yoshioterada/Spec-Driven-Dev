package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfileSessionProjection;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileSessionProjectionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class SessionActivityApplicationService {

    private static final Logger log = LoggerFactory.getLogger(SessionActivityApplicationService.class);

    private final ProfileSessionProjectionRepository sessionProjectionRepository;
    private final ProfileRepository profileRepository;
    private final ProfileCacheService profileCacheService;
    private final MeterRegistry meterRegistry;
    private final Timer sessionUpdateTimer;
    private final Counter sessionUpdateSuccessCounter;
    private final Counter sessionUpdateFailureCounter;
    private final Counter sessionUpdateMissingCounter;

    public SessionActivityApplicationService(
            ProfileSessionProjectionRepository sessionProjectionRepository,
            ProfileRepository profileRepository,
            ProfileCacheService profileCacheService,
            MeterRegistry meterRegistry) {
        this.sessionProjectionRepository = sessionProjectionRepository;
        this.profileRepository = profileRepository;
        this.profileCacheService = profileCacheService;
        this.meterRegistry = meterRegistry;
        this.sessionUpdateTimer = meterRegistry.timer("user.profile.auth_update.latency");
        this.sessionUpdateSuccessCounter = meterRegistry.counter("user.profile.auth_update.events", "result", "success");
        this.sessionUpdateFailureCounter = meterRegistry.counter("user.profile.auth_update.events", "result", "failure");
        this.sessionUpdateMissingCounter = meterRegistry.counter("user.profile.auth_update.events", "result", "missing");
    }

    @Transactional
    public void handleSessionEstablished(SessionEstablishedEvent event) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            upsertProjection(event.userId(), projection -> projection.setLastAuthenticatedAt(event.issuedAt()));
            refreshProfileCache(event.userId(), event.issuedAt());
            sample.stop(sessionUpdateTimer);
            sessionUpdateSuccessCounter.increment();
        } catch (RuntimeException ex) {
            sample.stop(sessionUpdateTimer);
            sessionUpdateFailureCounter.increment();
            throw ex;
        }
    }

    @Transactional
    public void handleAuthenticationFailure(AuthenticationFailureEvent event) {
        try {
            upsertProjection(event.userId(), projection -> projection.setLastFailedAt(event.occurredAt()));
        } catch (RuntimeException ex) {
            sessionUpdateFailureCounter.increment();
            throw ex;
        }
    }

    private void refreshProfileCache(String profileId, OffsetDateTime lastAuthenticatedAt) {
        try {
            profileRepository.findById(profileId).ifPresentOrElse(profile -> {
                ProfileView view = ProfileView.from(profile, lastAuthenticatedAt);
                profileCacheService.store(view);
            }, () -> sessionUpdateMissingCounter.increment());
        } catch (DataAccessException ex) {
            log.debug("Unable to refresh profile cache for {}", profileId, ex);
        }
    }

    private void upsertProjection(String profileId, java.util.function.Consumer<ProfileSessionProjection> mutation) {
        ProfileSessionProjection projection = sessionProjectionRepository
                .findById(profileId)
                .orElseGet(() -> new ProfileSessionProjection(profileId));
        mutation.accept(projection);
        sessionProjectionRepository.save(projection);
    }

    public record SessionEstablishedEvent(
            String userId,
            String sessionId,
            OffsetDateTime issuedAt,
            String deviceHash,
            String correlationId,
            String traceId,
            OffsetDateTime occurredAt) {
    }

    public record AuthenticationFailureEvent(
            String userId,
            String reason,
            OffsetDateTime occurredAt,
            String correlationId,
            String traceId) {
    }
}
