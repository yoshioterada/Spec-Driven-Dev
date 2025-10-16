package com.skishop.platform.authentication.dto;

import java.util.List;
import org.springframework.lang.Nullable;

public record SessionCollection(List<SessionSummary> sessions, @Nullable String nextCursor) {
}
