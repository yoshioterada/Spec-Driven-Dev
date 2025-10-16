package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.SyncCheckpointEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SyncCheckpointJpaRepository extends JpaRepository<SyncCheckpointEntity, String> {}
