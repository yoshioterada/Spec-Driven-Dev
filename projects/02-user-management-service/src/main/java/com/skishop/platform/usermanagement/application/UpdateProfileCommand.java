package com.skishop.platform.usermanagement.application;

import java.util.Locale;

public record UpdateProfileCommand(
	String firstName,
	String lastName,
	String email,
	Locale locale,
	boolean marketingOptIn,
	String correlationId,
	String traceId) {}
