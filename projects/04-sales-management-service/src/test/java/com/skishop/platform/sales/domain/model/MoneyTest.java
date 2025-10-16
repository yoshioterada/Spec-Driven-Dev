package com.skishop.platform.sales.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    
    @Test
    void shouldCreateMoneyWithValidParameters() {
        // When
        Money money = Money.of("JPY", new BigDecimal("100.50"));
        
        // Then
        assertEquals("JPY", money.getCurrency());
        assertEquals(new BigDecimal("100.50"), money.getValue());
    }
    
    @Test
    void shouldCreateZeroMoney() {
        // When
        Money money = Money.zero("USD");
        
        // Then
        assertEquals("USD", money.getCurrency());
        assertEquals(BigDecimal.ZERO, money.getValue());
    }
    
    @Test
    void shouldAddMoneyWithSameCurrency() {
        // Given
        Money money1 = Money.of("JPY", new BigDecimal("100"));
        Money money2 = Money.of("JPY", new BigDecimal("50"));
        
        // When
        Money result = money1.add(money2);
        
        // Then
        assertEquals(new BigDecimal("150"), result.getValue());
        assertEquals("JPY", result.getCurrency());
    }
    
    @Test
    void shouldSubtractMoneyWithSameCurrency() {
        // Given
        Money money1 = Money.of("JPY", new BigDecimal("100"));
        Money money2 = Money.of("JPY", new BigDecimal("30"));
        
        // When
        Money result = money1.subtract(money2);
        
        // Then
        assertEquals(new BigDecimal("70"), result.getValue());
    }
    
    @Test
    void shouldThrowExceptionWhenAddingDifferentCurrencies() {
        // Given
        Money money1 = Money.of("JPY", new BigDecimal("100"));
        Money money2 = Money.of("USD", new BigDecimal("50"));
        
        // When & Then
        assertThrows(IllegalArgumentException.class, () -> {
            money1.add(money2);
        });
    }
    
    @Test
    void shouldThrowExceptionWhenValueIsNegative() {
        // When & Then
        assertThrows(IllegalArgumentException.class, () -> {
            Money.of("JPY", new BigDecimal("-100"));
        });
    }
    
    @Test
    void shouldBeEqualWhenSameCurrencyAndValue() {
        // Given
        Money money1 = Money.of("JPY", new BigDecimal("100"));
        Money money2 = Money.of("JPY", new BigDecimal("100"));
        
        // When & Then
        assertEquals(money1, money2);
        assertEquals(money1.hashCode(), money2.hashCode());
    }
}
