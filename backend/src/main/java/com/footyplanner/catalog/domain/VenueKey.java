package com.footyplanner.catalog.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Derives deterministic {@code venue_key} values matching the format seeded in
 * {@code catalog.venue_overrides} ({@code name|city|country}, lowercased with
 * {@link Locale#ROOT} while preserving diacritics).
 */
public final class VenueKey {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private VenueKey() {}

    public static String from(String name, String city, String country) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("venue name must not be blank");
        }
        return normalize(name) + "|" + normalize(city) + "|" + normalize(country);
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        return WHITESPACE.matcher(trimmed).replaceAll(" ").toLowerCase(Locale.ROOT);
    }
}
