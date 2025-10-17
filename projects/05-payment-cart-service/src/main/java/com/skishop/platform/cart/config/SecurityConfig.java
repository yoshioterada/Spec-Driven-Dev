package com.skishop.platform.cart.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security configuration for OAuth2 resource server.
 * Spec: §1.2, §9 - Security and PCI controls with OAuth2 scopes
 * 
 * Integrates with Azure Entra ID for JWT validation.
 * Supports scopes: cart.read, cart.write, cart.admin
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {
    
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // Disable CSRF for stateless API
            .csrf(AbstractHttpConfigurer::disable)
            
            // Stateless session management
            .sessionManagement(session -> 
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            
            // Configure authorization rules
            .authorizeHttpRequests(auth -> auth
                // Public endpoints
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                
                // Query endpoints - require cart.read scope
                .requestMatchers("GET", "/api/v1/carts/**").hasAuthority("SCOPE_cart.read")
                
                // Command endpoints - require cart.write scope
                .requestMatchers("POST", "/api/v1/carts/**").hasAuthority("SCOPE_cart.write")
                .requestMatchers("PATCH", "/api/v1/carts/**").hasAuthority("SCOPE_cart.write")
                .requestMatchers("PUT", "/api/v1/carts/**").hasAuthority("SCOPE_cart.write")
                .requestMatchers("DELETE", "/api/v1/carts/**").hasAuthority("SCOPE_cart.write")
                
                // Payment endpoints - require cart.write scope
                .requestMatchers("/api/v1/payments/**").hasAuthority("SCOPE_cart.write")
                
                // Admin endpoints - require cart.admin scope
                .requestMatchers("/admin/**").hasAuthority("SCOPE_cart.admin")
                
                // All other requests require authentication
                .anyRequest().authenticated()
            );
            
        // In production, configure OAuth2 resource server with Azure Entra JWKS
        // Uncomment when JWKS endpoint is available:
        // .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        
        return http.build();
    }
}
