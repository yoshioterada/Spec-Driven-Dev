package com.skishop.platform.point.domain.service;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;

/**
 * Domain service implementing ledger integrity with SHA-256 checksum chaining.
 * Each journal entry includes a checksum that references the prior entry for the customer,
 * creating a tamper-evident chain per spec §7.3.1 and §12.2.
 */
@Service
public class LedgerDomainService {

    private static final Logger logger = LoggerFactory.getLogger(LedgerDomainService.class);
    private static final String HASH_ALGORITHM = "SHA-256";

    private final PointsJournalRepository journalRepository;

    public LedgerDomainService(PointsJournalRepository journalRepository) {
        this.journalRepository = journalRepository;
    }

    /**
     * Creates a journal entry with checksum chaining.
     * The checksum is computed from: previousChecksum + currentEntry data.
     */
    public PointsJournal createJournalWithChecksum(
            String customerId,
            JournalType type,
            Long points,
            String referenceId,
            String reason,
            String performedBy) {

        // Get the most recent journal entry for this customer
        var recentJournals = journalRepository.findByCustomerIdOrderByOccurredAtDesc(
            customerId,
            PageRequest.of(0, 1)
        );

        String previousChecksum = "";
        if (recentJournals.hasContent()) {
            PointsJournal previous = recentJournals.getContent().get(0);
            if (previous.getChecksum() != null) {
                previousChecksum = previous.getChecksum();
            }
        }

        // Create the journal entry
        String journalId = UlidCreator.getMonotonicUlid().toLowerCase();
        PointsJournal journal = new PointsJournal(
            journalId,
            customerId,
            type,
            points,
            referenceId,
            reason
        );
        journal.setPerformedBy(performedBy);

        // Compute checksum: SHA-256(previousChecksum + journalData)
        String checksum = computeChecksum(journal, previousChecksum);
        journal.setChecksum(checksum);

        return journal;
    }

    /**
     * Computes SHA-256 checksum for a journal entry.
     * Format: SHA-256(previousChecksum + "|" + id + "|" + customerId + "|" + type + "|" + points + "|" + timestamp)
     */
    private String computeChecksum(PointsJournal journal, String previousChecksum) {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);

            // Build the data string to hash
            String data = String.format("%s|%s|%s|%s|%d|%s",
                previousChecksum,
                journal.getId(),
                journal.getCustomerId(),
                journal.getType(),
                journal.getPoints(),
                journal.getOccurredAt() != null ? journal.getOccurredAt().toString() : OffsetDateTime.now().toString()
            );

            byte[] hashBytes = digest.digest(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);

        } catch (NoSuchAlgorithmException e) {
            logger.error("Failed to compute checksum: algorithm {} not available", HASH_ALGORITHM, e);
            throw new RuntimeException("Failed to compute ledger checksum", e);
        }
    }

    /**
     * Verifies the integrity of the journal chain for a customer.
     * Returns true if all checksums are valid, false if tampering is detected.
     */
    public boolean verifyJournalChain(String customerId) {
        var journals = journalRepository.findByCustomerIdOrderByOccurredAtDesc(
            customerId,
            org.springframework.data.domain.Pageable.unpaged()
        );

        if (!journals.hasContent()) {
            return true; // No journals, chain is valid
        }

        var journalList = journals.getContent();
        String previousChecksum = "";

        // Verify in chronological order (reverse the list)
        for (int i = journalList.size() - 1; i >= 0; i--) {
            PointsJournal journal = journalList.get(i);
            
            // Skip journals without checksums (legacy data)
            if (journal.getChecksum() == null) {
                continue;
            }
            
            // Compute expected checksum
            String expectedChecksum = computeChecksum(journal, previousChecksum);
            
            // Compare with stored checksum
            if (!expectedChecksum.equals(journal.getChecksum())) {
                logger.error("Checksum mismatch for journal {}: expected={}, actual={}",
                    journal.getId(), expectedChecksum, journal.getChecksum());
                return false;
            }
            
            previousChecksum = journal.getChecksum();
        }

        return true;
    }
}
