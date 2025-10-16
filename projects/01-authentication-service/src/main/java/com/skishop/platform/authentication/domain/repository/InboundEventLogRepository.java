package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.InboundEventLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface InboundEventLogRepository extends JpaRepository<InboundEventLog, String> {
}
