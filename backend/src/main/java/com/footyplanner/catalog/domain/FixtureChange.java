package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.Objects;

public record FixtureChange(
        Long id, String fixtureEspnId, String changeType, String oldValue, String newValue, Instant detectedAt) {

    public FixtureChange {
        Objects.requireNonNull(fixtureEspnId, "fixtureEspnId must not be null");
        Objects.requireNonNull(changeType, "changeType must not be null");
    }
}
