package com.skishop.platform.sales.application.saga.config;

import com.skishop.platform.sales.application.saga.OrderSagaEvent;
import com.skishop.platform.sales.application.saga.OrderSagaState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.statemachine.config.EnableStateMachineFactory;
import org.springframework.statemachine.config.StateMachineConfigurerAdapter;
import org.springframework.statemachine.config.builders.StateMachineConfigurationConfigurer;
import org.springframework.statemachine.config.builders.StateMachineStateConfigurer;
import org.springframework.statemachine.config.builders.StateMachineTransitionConfigurer;
import org.springframework.statemachine.listener.StateMachineListenerAdapter;
import org.springframework.statemachine.state.State;

import java.util.EnumSet;

/**
 * Spring State Machine configuration for Order Saga orchestration.
 * Spec §3.1, §3.2 - Saga orchestrator with guards, compensation, and retry policies.
 * 
 * Defines states, events, and transitions for order processing workflow.
 */
@Configuration
@EnableStateMachineFactory(name = "orderSagaStateMachineFactory")
public class OrderSagaStateMachineConfig extends StateMachineConfigurerAdapter<OrderSagaState, OrderSagaEvent> {
    
    private static final Logger log = LoggerFactory.getLogger(OrderSagaStateMachineConfig.class);
    
    @Override
    public void configure(StateMachineConfigurationConfigurer<OrderSagaState, OrderSagaEvent> config) throws Exception {
        config
            .withConfiguration()
            .autoStartup(true)
            .listener(new OrderSagaListener());
    }
    
    @Override
    public void configure(StateMachineStateConfigurer<OrderSagaState, OrderSagaEvent> states) throws Exception {
        states
            .withStates()
            .initial(OrderSagaState.INIT)
            .states(EnumSet.allOf(OrderSagaState.class))
            .end(OrderSagaState.COMPLETED)
            .end(OrderSagaState.CANCELLED)
            .end(OrderSagaState.FAILED);
    }
    
    @Override
    public void configure(StateMachineTransitionConfigurer<OrderSagaState, OrderSagaEvent> transitions) throws Exception {
        transitions
            // Initial checkout
            .withExternal()
                .source(OrderSagaState.INIT)
                .target(OrderSagaState.WAITING_FOR_PAYMENT)
                .event(OrderSagaEvent.CHECKOUT_INITIATED)
            .and()
            
            // Payment authorized
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_PAYMENT)
                .target(OrderSagaState.WAITING_FOR_INVENTORY)
                .event(OrderSagaEvent.PAYMENT_AUTHORIZED)
            .and()
            
            // Payment failed - trigger compensation
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_PAYMENT)
                .target(OrderSagaState.FAILED)
                .event(OrderSagaEvent.PAYMENT_FAILED)
            .and()
            
            // Inventory confirmed
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_INVENTORY)
                .target(OrderSagaState.FULFILLING)
                .event(OrderSagaEvent.INVENTORY_CONFIRMED)
            .and()
            
            // Inventory failed - trigger compensation
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_INVENTORY)
                .target(OrderSagaState.FAILED)
                .event(OrderSagaEvent.INVENTORY_FAILED)
            .and()
            
            // Shipment created
            .withExternal()
                .source(OrderSagaState.FULFILLING)
                .target(OrderSagaState.FULFILLING)
                .event(OrderSagaEvent.SHIPMENT_CREATED)
            .and()
            
            // Delivery completed
            .withExternal()
                .source(OrderSagaState.FULFILLING)
                .target(OrderSagaState.COMPLETED)
                .event(OrderSagaEvent.DELIVERY_COMPLETED)
            .and()
            
            // Cancel from any state
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_PAYMENT)
                .target(OrderSagaState.CANCELLED)
                .event(OrderSagaEvent.CANCEL_REQUESTED)
            .and()
            .withExternal()
                .source(OrderSagaState.WAITING_FOR_INVENTORY)
                .target(OrderSagaState.CANCELLED)
                .event(OrderSagaEvent.CANCEL_REQUESTED)
            .and()
            .withExternal()
                .source(OrderSagaState.FULFILLING)
                .target(OrderSagaState.CANCELLED)
                .event(OrderSagaEvent.CANCEL_REQUESTED)
            .and()
            
            // Compensation from failed states
            .withExternal()
                .source(OrderSagaState.FAILED)
                .target(OrderSagaState.CANCELLED)
                .event(OrderSagaEvent.COMPENSATION_TRIGGERED);
    }
    
    /**
     * Listener for saga state transitions.
     * Logs state changes and can trigger compensating actions.
     */
    private static class OrderSagaListener extends StateMachineListenerAdapter<OrderSagaState, OrderSagaEvent> {
        
        @Override
        public void stateChanged(State<OrderSagaState, OrderSagaEvent> from, State<OrderSagaState, OrderSagaEvent> to) {
            if (from != null && to != null) {
                log.info("Order saga state transition: {} -> {}", from.getId(), to.getId());
            }
        }
    }
}
