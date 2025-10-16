package com.skishop.platform.usermanagement.security;

import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {

    private final SecurityProperties securityProperties;

    public SecurityConfiguration(SecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        if (!securityProperties.isEnabled()) {
            http.csrf(csrf -> csrf.disable());
            http.authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }

        http.csrf(csrf -> csrf.disable());
    http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    http.formLogin(form -> form.disable());
    http.logout(logout -> logout.disable());
    http.authorizeHttpRequests(authorize -> authorize
        .requestMatchers("/actuator/health", "/actuator/info")
        .permitAll()
        .anyRequest()
        .authenticated());

        if (securityProperties.getBasic().isEnabled()) {
            http.httpBasic(Customizer.withDefaults());
        }

        return http.build();
    }

    @Bean
    UserDetailsService userDetailsService(PasswordEncoder passwordEncoder) {
        if (!securityProperties.isEnabled() || !securityProperties.getBasic().isEnabled()) {
            return new InMemoryUserDetailsManager();
        }

        List<String> roles = securityProperties.getBasic().getRoles();
        String password = securityProperties.getBasic().getPassword();
        User.UserBuilder builder = User.withUsername(securityProperties.getBasic().getUsername())
                .roles(roles.toArray(String[]::new));
        if (password.startsWith("{")) {
            builder.password(password);
        } else {
            builder.password(passwordEncoder.encode(password));
        }
        UserDetails userDetails = builder.build();
        return new InMemoryUserDetailsManager(userDetails);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
