package com.skishop.platform.support.domain.repository;

import com.skishop.platform.support.domain.entity.CaseSLATimer;
import com.skishop.platform.support.domain.valueobject.TimerStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository interface for CaseSLATimer entity.
 */
@Repository
public interface CaseSLATimerRepository extends JpaRepository<CaseSLATimer, String> {

    /**
     * Find all active timers for a specific case.
     */
    @Query("SELECT t FROM CaseSLATimer t WHERE t.supportCase.caseId = :caseId AND t.status = :status")
    List<CaseSLATimer> findByCaseIdAndStatus(@Param("caseId") String caseId, @Param("status") TimerStatus status);

    /**
     * Find all timers for a specific case (any status).
     */
    @Query("SELECT t FROM CaseSLATimer t WHERE t.supportCase.caseId = :caseId")
    List<CaseSLATimer> findByCaseId(@Param("caseId") String caseId);

    /**
     * Find all due timers (active or snoozed) before a certain time.
     */
    @Query("SELECT t FROM CaseSLATimer t WHERE t.dueAt <= :dueAt AND t.status IN :statuses ORDER BY t.dueAt ASC")
    List<CaseSLATimer> findDueTimers(@Param("dueAt") Instant dueAt, @Param("statuses") List<TimerStatus> statuses);

    /**
     * Find all due timers (active and warned) before a certain time.
     * Used by SLASchedulerService for breach detection.
     */
    default List<CaseSLATimer> findDueTimers(Instant dueAt) {
        return findDueTimers(dueAt, List.of(TimerStatus.ACTIVE, TimerStatus.WARNED));
    }
}
