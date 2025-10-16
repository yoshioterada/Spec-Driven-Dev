package com.skishop.platform.usermanagement.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.ContactBounceApplicationService.ContactChannelBouncedMessage;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileContact;
import com.skishop.platform.usermanagement.domain.model.ProfileContactChannel;
import com.skishop.platform.usermanagement.domain.model.ProfileAuditAction;
import com.skishop.platform.usermanagement.domain.model.ProfileConsentType;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileContactRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileConsentRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.time.OffsetDateTime;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class ContactBounceApplicationServiceIT extends AbstractIntegrationTest {

    @Autowired
    private ContactBounceApplicationService contactBounceApplicationService;

    @Autowired
    private ProfileRepository profileRepository;

    @Autowired
    private ProfileContactRepository profileContactRepository;

    @Autowired
    private ProfileAuditRepository profileAuditRepository;

    @Autowired
    private ProfileConsentRepository profileConsentRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private Profile profile;
    private ProfileContact contact;

    @BeforeEach
    void setup() {
        profile = new Profile(
                UlidCreator.getMonotonicUlid().toString(),
                "Bounced",
                "User",
                "bounced.user@example.com",
                Locale.US,
                true);
        profile = profileRepository.save(profile);

        contact = new ProfileContact(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfileContactChannel.EMAIL,
                "bounced.user@example.com",
                true);
        contact.markVerified(OffsetDateTime.now().minusDays(1));
        profileContactRepository.save(contact);
    }

    @Test
    void bounceMarksContactAndRevokesMarketingConsent() {
        OffsetDateTime occurredAt = OffsetDateTime.now();
        ContactChannelBouncedMessage message = new ContactChannelBouncedMessage(
                profile.getId(),
                ProfileContactChannel.EMAIL,
                "hard-bounce",
                occurredAt,
                "notification-service",
                "system",
                "corr-123",
                "trace-456");

        contactBounceApplicationService.handleBounce(message);

        Profile updatedProfile = profileRepository.findById(profile.getId()).orElseThrow();
        assertThat(updatedProfile.isMarketingOptIn()).isFalse();

        ProfileContact updatedContact = profileContactRepository.findById(contact.getId()).orElseThrow();
        assertThat(updatedContact.getVerifiedAt()).isNull();
        assertThat(updatedContact.isVerificationRequired()).isTrue();
        assertThat(updatedContact.getBounceReason()).isEqualTo("hard-bounce");
        assertThat(updatedContact.getVerificationDueAt()).isNotNull();
        assertThat(updatedContact.getBounceAt()).isNotNull();

        assertThat(profileConsentRepository
                        .findFirstByProfileIdAndTypeOrderByUpdatedAtDesc(profile.getId(), ProfileConsentType.MARKETING_EMAIL))
                .isPresent()
                .get()
                .extracting(consent -> consent.isGranted())
                .isEqualTo(false);

        assertThat(profileAuditRepository.findAll()).anySatisfy(audit ->
                assertThat(audit.getAction()).isEqualTo(ProfileAuditAction.PROFILE_CONTACT_BOUNCED));

        assertThat(outboxEventRepository.findAll()).anySatisfy(event ->
                assertThat(event.getEventType()).isEqualTo("User.Contact.BounceRecorded"));
    }
}
