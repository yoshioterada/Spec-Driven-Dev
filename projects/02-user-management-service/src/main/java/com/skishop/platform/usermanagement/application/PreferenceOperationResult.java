package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreference;

public record PreferenceOperationResult(ProfilePreference preference, boolean created) {}
