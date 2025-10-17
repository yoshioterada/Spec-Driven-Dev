package com.skishop.platform.coupon.repository;

import com.skishop.platform.coupon.domain.CouponRedemption;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CouponRedemptionRepository extends JpaRepository<CouponRedemption, String> {

    List<CouponRedemption> findByCouponId(String couponId);
    
    Page<CouponRedemption> findByCouponIdOrderByRedeemedAtDesc(String couponId, Pageable pageable);

    Optional<CouponRedemption> findByOrderId(String orderId);

    List<CouponRedemption> findByCustomerId(String customerId);
}
