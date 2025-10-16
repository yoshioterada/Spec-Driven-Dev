package com.skishop.platform.sales.application.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.config.StateMachineFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates order saga workflow using Spring State Machine.
 * Spec §3.1, §3.2 - Saga coordinator with compensation and retry policies.
 * 
 * Manages order lifecycle state transitions and compensating actions.
 */
@Service
public class OrderSagaOrchestrator {
    
    private static final Logger log = LoggerFactory.getLogger(OrderSagaOrchestrator.class);
    
    private final StateMachineFactory<OrderSagaState, OrderSagaEvent> stateMachineFactory;
    
    public OrderSagaOrchestrator(StateMachineFactory<OrderSagaState, OrderSagaEvent> stateMachineFactory) {
        this.stateMachineFactory = stateMachineFactory;
    }
    
    /**
     * Start checkout saga for a new order.
     * Called from CartCheckoutEventListener.
     */
    public void startCheckoutSaga(String orderId) {
        log.info("Starting checkout saga for order: {}", orderId);
        
        try {
            // Create state machine instance for this order
            StateMachine<OrderSagaState, OrderSagaEvent> stateMachine = stateMachineFactory.getStateMachine(orderId);
            
            // Start the state machine
            stateMachine.startReactively().block();
            
            // Send initial event
            stateMachine.sendEvent(OrderSagaEvent.CHECKOUT_INITIATED);
            
            log.info("Checkout saga started for order: {}, current state: {}", 
                orderId, stateMachine.getState().getId());
            
        } catch (Exception e) {
            log.error("Failed to start checkout saga for order: {}", orderId, e);
            throw new RuntimeException("Saga orchestration failed", e);
        }
    }
    
    /**
     * Send event to saga state machine.
     */
    public void sendEvent(String orderId, OrderSagaEvent event) {
        log.info("Sending event {} to order saga: {}", event, orderId);
        
        try {
            StateMachine<OrderSagaState, OrderSagaEvent> stateMachine = stateMachineFactory.getStateMachine(orderId);
            stateMachine.sendEvent(event);
            
            log.info("Event {} sent to order saga: {}, current state: {}", 
                event, orderId, stateMachine.getState().getId());
            
        } catch (Exception e) {
            log.error("Failed to send event {} to order saga: {}", event, orderId, e);
            throw new RuntimeException("Saga event processing failed", e);
        }
    }
    
    /**
     * Get current saga state for an order.
     */
    public OrderSagaState getCurrentState(String orderId) {
        try {
            StateMachine<OrderSagaState, OrderSagaEvent> stateMachine = stateMachineFactory.getStateMachine(orderId);
            return stateMachine.getState().getId();
        } catch (Exception e) {
            log.error("Failed to get saga state for order: {}", orderId, e);
            return OrderSagaState.FAILED;
        }
    }
}
