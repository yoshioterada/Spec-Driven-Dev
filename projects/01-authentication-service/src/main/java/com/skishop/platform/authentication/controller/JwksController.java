package com.skishop.platform.authentication.controller;

import com.skishop.platform.authentication.jwks.IdentityProviderUnavailableException;
import com.skishop.platform.authentication.jwks.JwksService;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JwksController {

    private static final Logger log = LoggerFactory.getLogger(JwksController.class);

    private final JwksService jwksService;

    public JwksController(JwksService jwksService) {
        this.jwksService = jwksService;
    }

    @GetMapping("/.well-known/jwks.json")
    public ResponseEntity<?> jwks() {
        try {
            String payload = jwksService.fetchJwks();
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload);
        } catch (IdentityProviderUnavailableException ex) {
            log.error("Failed to fetch JWKS from provider {}", ex.providerType().canonicalName(), ex);
            ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
            problem.setTitle("JWKS metadata temporarily unavailable");
            problem.setDetail(ex.getMessage());
            problem.setType(URI.create("/problems/jwks-unavailable"));
            problem.setProperty("provider", ex.providerType().canonicalName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(problem);
        }
    }
}
