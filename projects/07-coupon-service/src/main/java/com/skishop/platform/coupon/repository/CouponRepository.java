package com.skishop.platform.coupon.repository;

import com.skishop.platform.coupon.domain.Coupon;
import com.skishop.platform.coupon.domain.CouponStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CouponRepository extends JpaRepository<Coupon, String> {

    Optional<Coupon> findByCode(String code);

    Optional<Coupon> findByCodeHash(String codeHash);

    List<Coupon> findByCampaignIdAndStatus(String campaignId, CouponStatus status);

    @Query("SELECT c FROM Coupon c JOIN CouponCustomer cc ON c.id = cc.couponId WHERE cc.customerId = :customerId AND c.status = :status")
    List<Coupon> findByCustomerIdAndStatus(@Param("customerId") String customerId, @Param("status") CouponStatus status);
}
