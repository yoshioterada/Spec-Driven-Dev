package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.PointsJournal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PointsJournalRepository extends JpaRepository<PointsJournal, String> {

    Page<PointsJournal> findByCustomerIdOrderByOccurredAtDesc(String customerId, Pageable pageable);

    Optional<PointsJournal> findByReferenceId(String referenceId);
    
    List<PointsJournal> findByReferenceId(String referenceId);
}
