package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileAudit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileAuditRepository extends JpaRepository<ProfileAudit, String> {}
