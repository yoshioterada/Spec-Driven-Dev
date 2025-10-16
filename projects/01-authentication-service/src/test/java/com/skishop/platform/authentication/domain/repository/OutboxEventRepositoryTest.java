package com.skishop.platform.authentication.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.skishop.platform.authentication.domain.model.OutboxEvent;
import com.skishop.platform.authentication.testing.PostgresTestContainer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OutboxEventRepositoryTest extends PostgresTestContainer {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void clean() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void shouldReturnPendingEventsInOccurredOrder() {
        OutboxEvent first = new OutboxEvent();
        first.setEventType("Identity.User.SessionEstablished");
        first.setOccurredAt(Instant.now().minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        first.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        outboxEventRepository.save(first);

        OutboxEvent published = new OutboxEvent();
        published.setEventType("Identity.User.SessionRevoked");
        published.setOccurredAt(Instant.now().minus(3, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        published.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        published.markPublished(Instant.now().minus(2, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        outboxEventRepository.save(published);

        OutboxEvent third = new OutboxEvent();
        third.setEventType("Identity.User.SessionEstablished");
        third.setOccurredAt(Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        third.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        outboxEventRepository.save(third);

        List<OutboxEvent> pending = outboxEventRepository.findTop100ByPublishedFalseOrderByOccurredAtAsc();
        assertThat(pending).hasSize(2);
        assertThat(pending.get(0).getOccurredAt()).isBefore(pending.get(1).getOccurredAt());
        assertThat(pending).allMatch(event -> !event.isPublished());
    }
}
