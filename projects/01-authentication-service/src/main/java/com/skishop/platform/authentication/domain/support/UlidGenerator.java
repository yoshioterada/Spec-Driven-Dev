package com.skishop.platform.authentication.domain.support;

import com.github.f4b6a3.ulid.UlidCreator;

public final class UlidGenerator {

    private UlidGenerator() {
    }

    public static String nextUlid() {
        return UlidCreator.getMonotonicUlid().toString();
    }
}
