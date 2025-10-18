package com.skishop.platform.support.application.service;

import com.skishop.platform.support.application.command.*;
import com.skishop.platform.support.domain.entity.*;
import com.skishop.platform.support.domain.repository.OutboxEventRepository;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.NoteVisibility;
import com.skishop.platform.support.domain.valueobject.SLAType;
import com.skishop.platform.support.domain.valueobject.TimerStatus;
import com.skishop.platform.support.infrastructure.config.SLAConfiguration;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.persistence.EntityNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Application service for managing support case lifecycle operations.
 * Coordinates domain logic, SLA scheduling, and event publishing.
 */
@Service
public class CaseApplicationService {

    private static final Logger log = LoggerFactory.getLogger(CaseApplicationService.class);

    private final SupportCaseRepository caseRepository;
    private final OutboxEventRepository outboxRepository;
    private final SLAConfiguration slaConfiguration;
    private final MeterRegistry meterRegistry;
    
    // Metrics
    private final Counter caseCreatedCounter;
    private final Counter caseClosedCounter;
    private final Counter caseEscalatedCounter;
    private final Timer checkoutLatencyTimer;

    public CaseApplicationService(
        SupportCaseRepository caseRepository,
        OutboxEventRepository outboxRepository,
        SLAConfiguration slaConfiguration,
        MeterRegistry meterRegistry
    ) {
        this.caseRepository = caseRepository;
        this.outboxRepository = outboxRepository;
        this.slaConfiguration = slaConfiguration;
        this.meterRegistry = meterRegistry;
        
        // Initialize metrics
        this.caseCreatedCounter = Counter.builder("support.case.created.total")
            .description("Total cases created")
            .register(meterRegistry);
        
        this.caseClosedCounter = Counter.builder("support.case.closed.total")
            .description("Total cases closed")
            .register(meterRegistry);
        
        this.caseEscalatedCounter = Counter.builder("support.case.escalated.total")
            .description("Total cases escalated")
            .register(meterRegistry);
        
        this.checkoutLatencyTimer = Timer.builder("support.case.create.latency")
            .description("Case creation latency")
            .register(meterRegistry);
    }

    /**
     * Create a new support case with SLA timers and publish CaseOpened event.
     */
    @Transactional
    public SupportCase createCase(CreateCaseCommand command) {
        Timer.Sample sample = Timer.start(meterRegistry);
        
        log.debug("Creating support case for user {}", command.userHash());

        // Create the support case
        SupportCase supportCase = new SupportCase(
            command.userHash(),
            command.category(),
            command.severity(),
            command.summary(),
            command.description()
        );

        // Set optional reference IDs
        if (command.orderId() != null) {
            supportCase.setOrderId(command.orderId());
        }
        if (command.shipmentId() != null) {
            supportCase.setShipmentId(command.shipmentId());
        }
        if (command.rmaId() != null) {
            supportCase.setRmaId(command.rmaId());
        }

        // Calculate and set SLA deadlines
        Instant now = Instant.now();
        Instant responseDueAt = now.plus(slaConfiguration.getResponseSLA(command.severity().name()));
        Instant resolutionDueAt = now.plus(slaConfiguration.getResolutionSLA(command.severity().name()));
        
        supportCase.setResponseDueAt(responseDueAt);
        supportCase.setResolutionDueAt(resolutionDueAt);

        // Create SLA timers
        CaseSLATimer responseTimer = new CaseSLATimer(supportCase.getCaseId(), SLAType.RESPONSE, responseDueAt);
        CaseSLATimer resolutionTimer = new CaseSLATimer(supportCase.getCaseId(), SLAType.RESOLUTION, resolutionDueAt);
        
        supportCase.addSLATimer(responseTimer);
        supportCase.addSLATimer(resolutionTimer);

        // Persist the case
        supportCase = caseRepository.save(supportCase);

        // Publish CaseOpened event via outbox
        publishCaseOpenedEvent(supportCase);
        
        // Record metrics
        caseCreatedCounter.increment();
        sample.stop(checkoutLatencyTimer);

        log.info("Created support case {} for user {} with severity {}", 
            supportCase.getCaseId(), command.userHash(), command.severity());

        return supportCase;
    }

    /**
     * Add a note to an existing support case.
     */
    @Transactional
    public SupportCase addNote(AddNoteCommand command) {
        log.debug("Adding note to case {}", command.caseId());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        CaseNote note = new CaseNote(
            command.authorHash(),
            command.visibility(),
            command.content()
        );

        supportCase.addNote(note);
        supportCase = caseRepository.save(supportCase);

        // Publish NoteAdded event
        publishNoteAddedEvent(supportCase, note);

        log.info("Added note {} to case {}", note.getNoteId(), command.caseId());

        return supportCase;
    }

    /**
     * Assign a support case to an agent.
     */
    @Transactional
    public SupportCase assignCase(AssignCaseCommand command) {
        log.debug("Assigning case {} to {}", command.caseId(), command.assigneeHash());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        supportCase.assignTo(command.assigneeHash());
        supportCase = caseRepository.save(supportCase);

        // Publish CaseAssigned event
        publishCaseAssignedEvent(supportCase);

        log.info("Assigned case {} to {}", command.caseId(), command.assigneeHash());

        return supportCase;
    }

    /**
     * Escalate a support case to the next tier.
     */
    @Transactional
    public SupportCase escalateCase(EscalateCaseCommand command) {
        log.debug("Escalating case {}", command.caseId());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        supportCase.escalate();
        supportCase = caseRepository.save(supportCase);

        // Add escalation note if reason provided
        if (command.reason() != null && !command.reason().isBlank()) {
            CaseNote escalationNote = new CaseNote(
                "system",
                NoteVisibility.INTERNAL,
                "Case escalated to tier " + supportCase.getEscalationLevel() + ": " + command.reason()
            );
            supportCase.addNote(escalationNote);
            supportCase = caseRepository.save(supportCase);
        }

        // Publish CaseEscalated event
        publishCaseEscalatedEvent(supportCase);
        
        // Record metric
        caseEscalatedCounter.increment();

        log.info("Escalated case {} to tier {}", command.caseId(), supportCase.getEscalationLevel());

        return supportCase;
    }

    /**
     * Close a support case with resolution details.
     */
    @Transactional
    public SupportCase closeCase(CloseCaseCommand command) {
        log.debug("Closing case {}", command.caseId());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        supportCase.close();

        // Add resolution note
        String resolutionContent = "Case closed with resolution code: " + command.resolutionCode();
        if (command.resolutionSummary() != null && !command.resolutionSummary().isBlank()) {
            resolutionContent += "\n" + command.resolutionSummary();
        }
        
        CaseNote resolutionNote = new CaseNote(
            "system",
            NoteVisibility.CUSTOMER,
            resolutionContent
        );
        supportCase.addNote(resolutionNote);

        // Cancel all active SLA timers
        supportCase.getSlaTimers().stream()
            .filter(timer -> timer.getStatus() == TimerStatus.ACTIVE || timer.getStatus() == TimerStatus.SNOOZED)
            .forEach(CaseSLATimer::cancel);

        supportCase = caseRepository.save(supportCase);

        // Publish CaseClosed event
        publishCaseClosedEvent(supportCase, command.resolutionCode());
        
        // Record metric
        caseClosedCounter.increment();

        log.info("Closed case {} with resolution {}", command.caseId(), command.resolutionCode());

        return supportCase;
    }

    /**
     * Update case properties (category, severity).
     */
    @Transactional
    public SupportCase updateCase(UpdateCaseCommand command) {
        log.debug("Updating case {}", command.caseId());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        boolean changed = false;

        if (command.category() != null) {
            supportCase.updateCategory(command.category());
            changed = true;
        }

        if (command.severity() != null && command.severity() != supportCase.getSeverity()) {
            supportCase.updateSeverity(command.severity());
            
            // Recalculate SLA deadlines if severity changes
            Instant now = Instant.now();
            supportCase.setResponseDueAt(now.plus(slaConfiguration.getResponseSLA(command.severity().name())));
            supportCase.setResolutionDueAt(now.plus(slaConfiguration.getResolutionSLA(command.severity().name())));
            
            changed = true;
        }

        if (changed) {
            supportCase = caseRepository.save(supportCase);
            log.info("Updated case {}", command.caseId());
        }

        return supportCase;
    }

    /**
     * Snooze SLA timers for a support case.
     * Used when case is waiting for external dependency or customer response.
     */
    @Transactional
    public SupportCase snoozeCase(SnoozeCaseCommand command) {
        log.debug("Snoozing case {} until {}", command.caseId(), command.snoozeUntil());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        // Snooze all active SLA timers
        supportCase.getSlaTimers().stream()
            .filter(timer -> timer.getStatus() == TimerStatus.ACTIVE)
            .forEach(timer -> timer.snooze(command.snoozeUntil()));

        // Add note about snooze
        CaseNote snoozeNote = new CaseNote(
            "system",
            NoteVisibility.INTERNAL,
            "Case snoozed until " + command.snoozeUntil() + ". Reason: " + command.snoozeReason()
        );
        supportCase.addNote(snoozeNote);

        supportCase = caseRepository.save(supportCase);

        log.info("Snoozed case {} until {}", command.caseId(), command.snoozeUntil());

        return supportCase;
    }

    /**
     * Resume snoozed SLA timers for a support case.
     */
    @Transactional
    public SupportCase resumeCase(ResumeCaseCommand command) {
        log.debug("Resuming case {}", command.caseId());

        SupportCase supportCase = caseRepository.findById(command.caseId())
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + command.caseId()));

        // Resume all snoozed SLA timers
        supportCase.getSlaTimers().stream()
            .filter(timer -> timer.getStatus() == TimerStatus.SNOOZED)
            .forEach(CaseSLATimer::resume);

        // Add note about resume
        CaseNote resumeNote = new CaseNote(
            "system",
            NoteVisibility.INTERNAL,
            "Case resumed from snooze"
        );
        supportCase.addNote(resumeNote);

        supportCase = caseRepository.save(supportCase);

        log.info("Resumed case {}", command.caseId());

        return supportCase;
    }

    /**
     * Process SLA scheduler tick for timer batch.
     * This is an internal operation called by the SLA scheduler.
     */
    @Transactional
    public void processSLATick(SLATickCommand command) {
        log.debug("Processing SLA tick batch {}", command.timerBatchId());

        // This method is called by SLASchedulerService
        // The actual breach detection is handled by the scheduler
        // This method exists to satisfy the API contract for manual tick triggering
        
        log.info("Processed SLA tick batch {} with {} timers", 
            command.timerBatchId(), command.timerIds().size());
    }

    // Event publishing methods

    private void publishCaseOpenedEvent(SupportCase supportCase) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("caseId", supportCase.getCaseId());
        payload.put("userHash", supportCase.getUserHash());
        payload.put("category", supportCase.getCategory());
        payload.put("severity", supportCase.getSeverity().name());
        payload.put("status", supportCase.getStatus().name());
        payload.put("responseDueAt", supportCase.getResponseDueAt().toString());
        payload.put("resolutionDueAt", supportCase.getResolutionDueAt().toString());
        payload.put("openedAt", supportCase.getOpenedAt().toString());

        OutboxEvent event = new OutboxEvent(
            "SupportCase",
            supportCase.getCaseId(),
            "Support.Case.Opened",
            payload
        );

        outboxRepository.save(event);
    }

    private void publishNoteAddedEvent(SupportCase supportCase, CaseNote note) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("caseId", supportCase.getCaseId());
        payload.put("noteId", note.getNoteId());
        payload.put("authorHash", note.getAuthorHash());
        payload.put("visibility", note.getVisibility().name());
        payload.put("createdAt", note.getCreatedAt().toString());

        OutboxEvent event = new OutboxEvent(
            "SupportCase",
            supportCase.getCaseId(),
            "Support.Case.NoteAdded",
            payload
        );

        outboxRepository.save(event);
    }

    private void publishCaseAssignedEvent(SupportCase supportCase) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("caseId", supportCase.getCaseId());
        payload.put("assigneeHash", supportCase.getCurrentAssigneeHash());
        payload.put("status", supportCase.getStatus().name());

        OutboxEvent event = new OutboxEvent(
            "SupportCase",
            supportCase.getCaseId(),
            "Support.Case.Assigned",
            payload
        );

        outboxRepository.save(event);
    }

    private void publishCaseEscalatedEvent(SupportCase supportCase) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("caseId", supportCase.getCaseId());
        payload.put("escalationLevel", supportCase.getEscalationLevel());
        payload.put("status", supportCase.getStatus().name());

        OutboxEvent event = new OutboxEvent(
            "SupportCase",
            supportCase.getCaseId(),
            "Support.Case.Escalated",
            payload
        );

        outboxRepository.save(event);
    }

    private void publishCaseClosedEvent(SupportCase supportCase, String resolutionCode) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("caseId", supportCase.getCaseId());
        payload.put("status", supportCase.getStatus().name());
        payload.put("resolutionCode", resolutionCode);
        payload.put("closedAt", supportCase.getClosedAt().toString());

        OutboxEvent event = new OutboxEvent(
            "SupportCase",
            supportCase.getCaseId(),
            "Support.Case.Closed",
            payload
        );

        outboxRepository.save(event);
    }
}
