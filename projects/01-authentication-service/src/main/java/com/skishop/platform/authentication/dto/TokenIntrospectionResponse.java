package com.skishop.platform.authentication.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenIntrospectionResponse(
        boolean active,
        String scope,
        String sub,
        Long exp) {
}
