package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.Profile;

public record ProfileCreationResult(Profile profile, boolean replayed) {}
