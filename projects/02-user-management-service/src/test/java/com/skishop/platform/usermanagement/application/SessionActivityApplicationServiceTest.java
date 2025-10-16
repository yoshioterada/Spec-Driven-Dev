package com.skishop.platform.usermanagement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileSessionProjection;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileSessionProjectionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class SessionActivityApplicationServiceTest {

    @Mock
    private ProfileSessionProjectionRepository projectionRepository;

    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private ProfileCacheService profileCacheService;

    private SimpleMeterRegistry meterRegistry;
    private SessionActivityApplicationService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        service = new SessionActivityApplicationService(
                projectionRepository, profileRepository, profileCacheService, meterRegistry);
    }

    @Test
    void handleSessionEstablished_updatesProjectionAndCache() {
        String profileId = "01HZX7V6RZQAX1Y2J3K4LMNOPQ";
        OffsetDateTime issuedAt = OffsetDateTime.now();
        ProfileSessionProjection projection = new ProfileSessionProjection(profileId);
        when(projectionRepository.findById(profileId)).thenReturn(Optional.of(projection));

        Profile profile = new Profile(profileId, "Mika", "Tanaka", "mika.tanaka@example.com", Locale.JAPAN, true);
        ReflectionTestUtils.setField(profile, "createdAt", issuedAt.minusDays(10));
        ReflectionTestUtils.setField(profile, "updatedAt", issuedAt.minusDays(1));
        ReflectionTestUtils.setField(profile, "version", 2L);
        when(profileRepository.findById(profileId)).thenReturn(Optional.of(profile));

        SessionActivityApplicationService.SessionEstablishedEvent event =
                new SessionActivityApplicationService.SessionEstablishedEvent(
                        profileId, "session-1", issuedAt, "device-x", "corr", "trace", issuedAt);

        service.handleSessionEstablished(event);

        ArgumentCaptor<ProfileSessionProjection> projectionCaptor = ArgumentCaptor.forClass(ProfileSessionProjection.class);
        verify(projectionRepository).save(projectionCaptor.capture());
        assertThat(projectionCaptor.getValue().getLastAuthenticatedAt()).isEqualTo(issuedAt);

        ArgumentCaptor<ProfileView> viewCaptor = ArgumentCaptor.forClass(ProfileView.class);
        verify(profileCacheService).store(viewCaptor.capture());
        ProfileView view = viewCaptor.getValue();
        assertThat(view.userId()).isEqualTo(profileId);
        assertThat(view.lastAuthenticatedAt()).isEqualTo(issuedAt);

        Counter successCounter = meterRegistry
                .find("user.profile.auth_update.events")
                .tags("result", "success")
                .counter();
        assertThat(successCounter).isNotNull();
        assertThat(successCounter.count()).isEqualTo(1.0d);
    }

    @Test
    void handleSessionEstablished_missingProfileIncrementsCounter() {
        String profileId = "01HZX7V6RZQAX1Y2J3K4LMNOPQ";
        OffsetDateTime issuedAt = OffsetDateTime.now();
        when(projectionRepository.findById(profileId)).thenReturn(Optional.of(new ProfileSessionProjection(profileId)));
        when(profileRepository.findById(profileId)).thenReturn(Optional.empty());

        SessionActivityApplicationService.SessionEstablishedEvent event =
                new SessionActivityApplicationService.SessionEstablishedEvent(
                        profileId, "session-1", issuedAt, null, null, null, issuedAt);

        service.handleSessionEstablished(event);

        Counter missingCounter = meterRegistry
                .find("user.profile.auth_update.events")
                .tags("result", "missing")
                .counter();
        assertThat(missingCounter).isNotNull();
        assertThat(missingCounter.count()).isEqualTo(1.0d);
        verify(profileCacheService, never()).store(any());
    }

    @Test
    void handleSessionEstablished_failureIncrementsFailureCounter() {
        String profileId = "01HZX7V6RZQAX1Y2J3K4LMNOPQ";
        OffsetDateTime issuedAt = OffsetDateTime.now();
        when(projectionRepository.findById(profileId)).thenReturn(Optional.of(new ProfileSessionProjection(profileId)));
        when(projectionRepository.save(any())).thenThrow(new IllegalStateException("db down"));

        SessionActivityApplicationService.SessionEstablishedEvent event =
                new SessionActivityApplicationService.SessionEstablishedEvent(
                        profileId, "session-1", issuedAt, null, null, null, issuedAt);

        assertThatThrownBy(() -> service.handleSessionEstablished(event)).isInstanceOf(IllegalStateException.class);

        Counter failureCounter = meterRegistry
                .find("user.profile.auth_update.events")
                .tags("result", "failure")
                .counter();
        assertThat(failureCounter).isNotNull();
        assertThat(failureCounter.count()).isEqualTo(1.0d);
    }

    @Test
    void handleAuthenticationFailure_updatesProjection() {
        String profileId = "01HZX7V6RZQAX1Y2J3K4LMNOPQ";
        OffsetDateTime occurredAt = OffsetDateTime.now();
        ProfileSessionProjection projection = new ProfileSessionProjection(profileId);
        when(projectionRepository.findById(profileId)).thenReturn(Optional.of(projection));

        SessionActivityApplicationService.AuthenticationFailureEvent event =
                new SessionActivityApplicationService.AuthenticationFailureEvent(
                        profileId, "invalid-otp", occurredAt, "corr", "trace");

        service.handleAuthenticationFailure(event);

        ArgumentCaptor<ProfileSessionProjection> projectionCaptor = ArgumentCaptor.forClass(ProfileSessionProjection.class);
        verify(projectionRepository).save(projectionCaptor.capture());
        assertThat(projectionCaptor.getValue().getLastFailedAt()).isEqualTo(occurredAt);
        verify(profileRepository, never()).findById(eq(profileId));
    }
}
