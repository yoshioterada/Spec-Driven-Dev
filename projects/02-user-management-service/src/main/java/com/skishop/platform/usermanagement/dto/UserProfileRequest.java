package com.skishop.platform.usermanagement.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserProfileRequest(
        @NotBlank(message = "firstName is required")
        @Size(max = 100, message = "firstName must be at most 100 characters")
        String firstName,

        @NotBlank(message = "lastName is required")
        @Size(max = 100, message = "lastName must be at most 100 characters")
        String lastName,

        @Email(message = "email must be valid")
        @Size(max = 255, message = "email must be at most 255 characters")
        String email,

        @Pattern(
                // Non-capturing group, anchored, hyphen only per BCP 47; bounded (max 10 subtags) to avoid catastrophic backtracking on malicious long input
                // Removed inner non-capturing group as it was unnecessary: (?:-(?:[a-zA-Z0-9]{1,8})) -> (?:-[a-zA-Z0-9]{1,8})
                regexp = "^[a-zA-Z]{2,8}(?:-[a-zA-Z0-9]{1,8}){0,10}$",
                message = "locale must follow BCP 47 format (e.g. ja-JP)")
        String locale,

        boolean marketingOptIn
) { }
