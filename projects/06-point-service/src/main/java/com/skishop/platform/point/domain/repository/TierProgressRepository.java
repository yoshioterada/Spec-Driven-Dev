package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.TierProgress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TierProgressRepository extends JpaRepository<TierProgress, String> {

    Optional<TierProgress> findByCustomerId(String customerId);
}
