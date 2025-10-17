package com.skishop.platform.coupon.repository;

import com.skishop.platform.coupon.domain.Campaign;
import com.skishop.platform.coupon.domain.CampaignStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface CampaignRepository extends JpaRepository<Campaign, String> {

    Page<Campaign> findByStatus(CampaignStatus status, Pageable pageable);

    @Query("SELECT c FROM Campaign c WHERE c.status = :status AND c.startAt <= :now AND c.endAt > :now")
    List<Campaign> findActiveCampaigns(@Param("status") CampaignStatus status, @Param("now") OffsetDateTime now);

    Optional<Campaign> findByIdAndStatus(String id, CampaignStatus status);
}
