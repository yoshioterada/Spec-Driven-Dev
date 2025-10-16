package com.skishop.platform.sales.domain.model;

import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.util.Objects;

@Embeddable
public class Money {
    
    private String currency;
    private BigDecimal value;
    
    protected Money() {
        // JPA
    }
    
    public Money(String currency, BigDecimal value) {
        this.currency = Objects.requireNonNull(currency, "Currency cannot be null");
        this.value = Objects.requireNonNull(value, "Value cannot be null");
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Money value cannot be negative");
        }
    }
    
    public static Money of(String currency, BigDecimal value) {
        return new Money(currency, value);
    }
    
    public static Money zero(String currency) {
        return new Money(currency, BigDecimal.ZERO);
    }
    
    public Money add(Money other) {
        if (!this.currency.equals(other.currency)) {
            throw new IllegalArgumentException("Cannot add money with different currencies");
        }
        return new Money(this.currency, this.value.add(other.value));
    }
    
    public Money subtract(Money other) {
        if (!this.currency.equals(other.currency)) {
            throw new IllegalArgumentException("Cannot subtract money with different currencies");
        }
        return new Money(this.currency, this.value.subtract(other.value));
    }
    
    public String getCurrency() {
        return currency;
    }
    
    public BigDecimal getValue() {
        return value;
    }
    
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Money money = (Money) o;
        return Objects.equals(currency, money.currency) && 
               Objects.equals(value, money.value);
    }
    
    @Override
    public int hashCode() {
        return Objects.hash(currency, value);
    }
    
    @Override
    public String toString() {
        return currency + " " + value;
    }
}
