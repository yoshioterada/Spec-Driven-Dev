package com.skishop.platform.support.application.service;

import com.skishop.platform.support.application.command.PrepareAttachmentCommand;
import com.skishop.platform.support.application.dto.AttachmentUploadResponse;
import com.skishop.platform.support.domain.entity.CaseAttachment;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import jakarta.persistence.EntityNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Service for managing case attachments.
 * Handles attachment preparation, SAS URL generation, and metadata persistence.
 */
@Service
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private final SupportCaseRepository caseRepository;

    @Value("${support.attachment.max-size-bytes:25000000}")
    private long maxSizeBytes;

    @Value("#{'${support.attachment.allowed-types}'.split(',')}")
    private List<String> allowedTypes;

    public AttachmentService(SupportCaseRepository caseRepository) {
        this.caseRepository = caseRepository;
    }

    /**
     * Prepare an attachment upload by generating a pre-signed URL.
     * This would integrate with Azure Blob Storage in production.
     */
    @Transactional
    public AttachmentUploadResponse prepareAttachmentUpload(PrepareAttachmentCommand command) {
        log.debug("Preparing attachment upload for case {}", command.caseId());

        // Validate case exists
        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        // Validate file size
        if (command.sizeBytes() > maxSizeBytes) {
            throw new IllegalArgumentException(
                String.format("File size %d exceeds maximum allowed size %d", 
                    command.sizeBytes(), maxSizeBytes)
            );
        }

        // Validate content type
        if (!allowedTypes.contains(command.contentType())) {
            throw new IllegalArgumentException(
                String.format("Content type %s is not allowed. Allowed types: %s",
                    command.contentType(), String.join(", ", allowedTypes))
            );
        }

        // Generate storage key (in production, this would be a blob path)
        String storageKey = generateStorageKey(command.caseId(), command.fileName());

        // Generate pre-signed URL (in production, this would use Azure Blob SAS)
        String uploadUrl = generatePresignedUrl(storageKey);

        // Calculate expiration time
        Instant expiresAt = Instant.now().plus(15, ChronoUnit.MINUTES);

        log.info("Prepared attachment upload for case {}: storageKey={}, expiresAt={}", 
            command.caseId(), storageKey, expiresAt);

        return new AttachmentUploadResponse(
            uploadUrl,
            storageKey,
            expiresAt.toString(),
            maxSizeBytes,
            allowedTypes.toArray(new String[0])
        );
    }

    /**
     * Finalize attachment upload after file has been uploaded to blob storage.
     * This should be called after successful upload to persist metadata.
     */
    @Transactional
    public void finalizeAttachment(
        String caseId,
        String fileName,
        String mediaType,
        String storageKey,
        Long sizeBytes,
        String checksum
    ) {
        log.debug("Finalizing attachment for case {}: {}", caseId, fileName);

        SupportCase supportCase = caseRepository.findById(caseId)
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + caseId));

        CaseAttachment attachment = new CaseAttachment(
            fileName,
            mediaType,
            storageKey,
            sizeBytes,
            checksum
        );

        supportCase.addAttachment(attachment);
        caseRepository.save(supportCase);

        log.info("Finalized attachment {} for case {}", attachment.getAttachmentId(), caseId);
    }

    /**
     * Generate a storage key for the attachment.
     */
    private String generateStorageKey(String caseId, String fileName) {
        String uuid = UUID.randomUUID().toString();
        return String.format("support-cases/%s/attachments/%s-%s", caseId, uuid, fileName);
    }

    /**
     * Generate a pre-signed URL for uploading.
     * In production, this would use Azure Blob Storage SAS token.
     */
    private String generatePresignedUrl(String storageKey) {
        // TODO: Integrate with Azure Blob Storage:
        // BlobContainerClient containerClient = blobServiceClient.getBlobContainerClient("support-attachments");
        // BlobClient blobClient = containerClient.getBlobClient(storageKey);
        // OffsetDateTime expiryTime = OffsetDateTime.now().plusMinutes(15);
        // BlobSasPermission permission = new BlobSasPermission().setWritePermission(true);
        // String sasToken = blobClient.generateSas(new BlobServiceSasSignatureValues(expiryTime, permission));
        // return blobClient.getBlobUrl() + "?" + sasToken;

        // For local development, return a placeholder URL
        return "https://local-storage.example.com/upload/" + storageKey;
    }
}
