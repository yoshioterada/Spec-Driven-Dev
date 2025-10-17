package com.skishop.platform.support.domain.repository;

import com.skishop.platform.support.domain.entity.CaseNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository interface for CaseNote entity.
 */
@Repository
public interface CaseNoteRepository extends JpaRepository<CaseNote, String> {

    /**
     * Find all notes for a specific case, ordered by creation time.
     */
    @Query("SELECT n FROM CaseNote n WHERE n.supportCase.caseId = :caseId ORDER BY n.createdAt ASC")
    List<CaseNote> findByCaseIdOrderByCreatedAt(@Param("caseId") String caseId);
}
