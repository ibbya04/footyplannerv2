package com.footyplanner.ingest.domain;

public record PendingVenue(String venueKey, String name, String city, String country) {

    public PendingVenue {
        if (venueKey == null || venueKey.isBlank()) {
            throw new IllegalArgumentException("venueKey must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }
}
