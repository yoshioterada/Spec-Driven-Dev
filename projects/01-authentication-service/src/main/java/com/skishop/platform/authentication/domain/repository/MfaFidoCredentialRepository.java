package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.MfaFidoCredential;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MfaFidoCredentialRepository extends JpaRepository<MfaFidoCredential, String> {

    Optional<MfaFidoCredential> findByCredentialId(String credentialId);
}
