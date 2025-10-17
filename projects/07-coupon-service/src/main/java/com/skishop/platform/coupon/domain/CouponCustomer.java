package com.skishop.platform.coupon.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.io.Serializable;
import java.time.OffsetDateTime;

@Entity
@Table(name = "coupon_customer", schema = "coupon")
@IdClass(CouponCustomer.CouponCustomerId.class)
@EntityListeners(AuditingEntityListener.class)
public class CouponCustomer {

    @Id
    @Column(name = "coupon_id", nullable = false, length = 26)
    private String couponId;

    @Id
    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;

    @CreatedDate
    @Column(name = "assigned_at", nullable = false)
    private OffsetDateTime assignedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private CouponAssignmentStatus status;

    public CouponCustomer() {
        this.status = CouponAssignmentStatus.ASSIGNED;
    }

    // Getters and setters
    public String getCouponId() { return couponId; }
    public void setCouponId(String couponId) { this.couponId = couponId; }
    
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    
    public OffsetDateTime getAssignedAt() { return assignedAt; }
    public void setAssignedAt(OffsetDateTime assignedAt) { this.assignedAt = assignedAt; }
    
    public CouponAssignmentStatus getStatus() { return status; }
    public void setStatus(CouponAssignmentStatus status) { this.status = status; }

    // Composite key class
    public static class CouponCustomerId implements Serializable {
        private String couponId;
        private String customerId;

        public CouponCustomerId() {}

        public CouponCustomerId(String couponId, String customerId) {
            this.couponId = couponId;
            this.customerId = customerId;
        }

        public String getCouponId() { return couponId; }
        public void setCouponId(String couponId) { this.couponId = couponId; }
        
        public String getCustomerId() { return customerId; }
        public void setCustomerId(String customerId) { this.customerId = customerId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            CouponCustomerId that = (CouponCustomerId) o;
            return couponId.equals(that.couponId) && customerId.equals(that.customerId);
        }

        @Override
        public int hashCode() {
            return 31 * couponId.hashCode() + customerId.hashCode();
        }
    }
}
