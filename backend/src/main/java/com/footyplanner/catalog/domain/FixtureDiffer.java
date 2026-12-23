package com.footyplanner.catalog.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Pure domain logic that compares an existing stored {@link Fixture} with an incoming one
 * and returns the travel-relevant changes to record in {@code catalog.fixture_changes}.
 */
public final class FixtureDiffer {

    /**
     * Routine matchday lifecycle statuses whose normal transitions (e.g. scheduled -> in progress
     * -> full time) are not travel disruptions and should not clutter {@code catalog.fixture_changes}.
     */
    private static final Set<String> ROUTINE_STATUS_NAMES = Set.of(
            "STATUS_SCHEDULED",
            "STATUS_FIRST_HALF",
            "STATUS_HALFTIME",
            "STATUS_SECOND_HALF",
            "STATUS_IN_PROGRESS",
            "STATUS_END_OF_REGULATION",
            "STATUS_EXTRA_TIME",
            "STATUS_PENALTIES",
            "STATUS_SHOOTOUT",
            "STATUS_FULL_TIME",
            "STATUS_FINAL_AET",
            "STATUS_FINAL_PEN");

    private FixtureDiffer() {}

    public record DetectedChange(FixtureChangeType type, String oldValue, String newValue) {
        public DetectedChange {
            Objects.requireNonNull(type, "type must not be null");
        }
    }

    public static List<DetectedChange> diff(Fixture existing, Fixture incoming) {
        Objects.requireNonNull(incoming, "incoming fixture must not be null");
        if (existing == null) {
            return List.of();
        }
        if (!existing.espnId().equals(incoming.espnId())) {
            throw new IllegalArgumentException(
                    "Cannot diff fixtures with different espnIds: " + existing.espnId() + " vs " + incoming.espnId());
        }

        List<DetectedChange> changes = new ArrayList<>();

        if (!existing.kickoffAt().equals(incoming.kickoffAt())) {
            changes.add(new DetectedChange(
                    FixtureChangeType.KICKOFF_MOVED,
                    existing.kickoffAt().toString(),
                    incoming.kickoffAt().toString()));
        }

        if (!existing.timeValid() && incoming.timeValid()) {
            changes.add(new DetectedChange(FixtureChangeType.TIME_CONFIRMED, "false", "true"));
        }

        if (!Objects.equals(existing.venueKey(), incoming.venueKey())) {
            changes.add(new DetectedChange(FixtureChangeType.VENUE_CHANGED, existing.venueKey(), incoming.venueKey()));
        }

        if (!existing.statusName().equals(incoming.statusName())
                && isDisruptionTransition(existing.statusName(), incoming.statusName())) {
            changes.add(
                    new DetectedChange(FixtureChangeType.STATUS_CHANGED, existing.statusName(), incoming.statusName()));
        }

        return List.copyOf(changes);
    }

    private static boolean isDisruptionTransition(String oldStatus, String newStatus) {
        return !ROUTINE_STATUS_NAMES.contains(oldStatus) || !ROUTINE_STATUS_NAMES.contains(newStatus);
    }
}
