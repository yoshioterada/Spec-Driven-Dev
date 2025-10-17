package com.skishop.platform.sales.infrastructure.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Security configuration for Sales Management Service.
 * Spec §7, §6.1.1 - JWT validation with Azure Entra ID and RBAC enforcement.
 * 
 * Configures OAuth2 resource server with:
 * - JWT validation against Azure Entra JWKS
 * - Role and scope claim mapping
 * - Method-level security with @PreAuthorize
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {
    
    @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}")
    private String issuerUri;
    
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Public endpoints
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
                
                // Protected endpoints - require authentication
                .requestMatchers("/api/v1/orders/**").authenticated()
                .requestMatchers("/api/v1/shipments/**").authenticated()
                .requestMatchers("/api/v1/procurement-tasks/**").hasAuthority("SCOPE_sales.admin")
                .requestMatchers("/api/v1/admin/**").hasAuthority("SCOPE_sales.admin")
                
                // All other requests require authentication
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .jwtAuthenticationConverter(jwtAuthenticationConverter())
                )
            );
        
        return http.build();
    }
    
    /**
     * Converts JWT claims to Spring Security authorities.
     * Maps both 'roles' and 'scp' claims to authorities.
     * Spec §8 - Merge JWT roles and scp claims into authorities.
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new JwtGrantedAuthoritiesConverter());
        return converter;
    }
    
    /**
     * Custom converter that extracts authorities from JWT claims.
     * Handles both 'roles' and 'scp' (scope) claims from Azure Entra ID.
     */
    private static class JwtGrantedAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
        
        @Override
        public Collection<GrantedAuthority> convert(Jwt jwt) {
            List<GrantedAuthority> authorities = new ArrayList<>();
            
            // Extract roles claim
            Object rolesClaim = jwt.getClaim("roles");
            if (rolesClaim instanceof Collection<?>) {
                authorities.addAll(((Collection<?>) rolesClaim).stream()
                    .filter(role -> role instanceof String)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .collect(Collectors.toList()));
            }
            
            // Extract scp (scope) claim
            Object scpClaim = jwt.getClaim("scp");
            if (scpClaim instanceof String) {
                String[] scopes = ((String) scpClaim).split(" ");
                for (String scope : scopes) {
                    authorities.add(new SimpleGrantedAuthority("SCOPE_" + scope));
                }
            }
            
            // Extract scp as list (alternative format)
            if (scpClaim instanceof Collection<?>) {
                authorities.addAll(((Collection<?>) scpClaim).stream()
                    .filter(scope -> scope instanceof String)
                    .map(scope -> new SimpleGrantedAuthority("SCOPE_" + scope))
                    .collect(Collectors.toList()));
            }
            
            return authorities;
        }
    }
}
