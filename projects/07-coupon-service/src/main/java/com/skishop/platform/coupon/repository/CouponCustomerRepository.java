package com.skishop.platform.coupon.repository;

import com.skishop.platform.coupon.domain.CouponCustomer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CouponCustomerRepository extends JpaRepository<CouponCustomer, CouponCustomer.CouponCustomerId> {

    List<CouponCustomer> findByCustomerId(String customerId);

    List<CouponCustomer> findByCouponId(String couponId);
}
