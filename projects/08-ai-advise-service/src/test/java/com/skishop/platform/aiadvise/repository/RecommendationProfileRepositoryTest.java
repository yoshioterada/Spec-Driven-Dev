package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.config.TestContainersConfiguration;
import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestContainersConfiguration.class)
class RecommendationProfileRepositoryTest {

    @Autowired
    private RecommendationProfileRepository repository;

    @Test
    void shouldSaveAndFindProfile() {
        // Given
        String customerHash = "test-customer-hash-123";
        RecommendationProfile profile = new RecommendationProfile(customerHash);
        profile.updatePreferenceWeight("SKI", 5.0);
        profile.updateTier("GOLD");

        // When
        RecommendationProfile saved = repository.save(profile);
        RecommendationProfile found = repository.findByCustomerHash(customerHash).orElse(null);

        // Then
        assertThat(saved).isNotNull();
        assertThat(saved.getId()).isNotNull();
        assertThat(found).isNotNull();
        assertThat(found.getCustomerHash()).isEqualTo(customerHash);
        assertThat(found.getTier()).isEqualTo("GOLD");
        assertThat(found.getPreferenceWeights()).containsEntry("SKI", 5.0);
    }

    @Test
    void shouldReturnEmptyWhenProfileNotFound() {
        // When
        var result = repository.findByCustomerHash("non-existent");

        // Then
        assertThat(result).isEmpty();
    }

    @Test
    void shouldCheckExistenceByCustomerHash() {
        // Given
        String customerHash = "test-customer-456";
        RecommendationProfile profile = new RecommendationProfile(customerHash);
        repository.save(profile);

        // When & Then
        assertThat(repository.existsByCustomerHash(customerHash)).isTrue();
        assertThat(repository.existsByCustomerHash("other-hash")).isFalse();
    }
}
