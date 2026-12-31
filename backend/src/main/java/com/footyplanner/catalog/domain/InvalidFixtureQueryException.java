package com.footyplanner.catalog.domain;

import java.util.List;
import java.util.Objects;

public final class InvalidFixtureQueryException extends RuntimeException {

    private final List<QueryViolation> violations;

    public InvalidFixtureQueryException(List<QueryViolation> violations) {
        super(formatMessage(violations));
        this.violations = List.copyOf(violations);
    }

    public List<QueryViolation> violations() {
        return violations;
    }

    private static String formatMessage(List<QueryViolation> violations) {
        Objects.requireNonNull(violations, "violations must not be null");
        if (violations.isEmpty()) {
            return "Invalid fixture query";
        }
        if (violations.size() == 1) {
            QueryViolation v = violations.getFirst();
            return v.field() + ": " + v.message();
        }
        return "Invalid fixture query (" + violations.size() + " validation errors)";
    }

    public record QueryViolation(String field, String message) {
        public QueryViolation {
            Objects.requireNonNull(field, "field must not be null");
            Objects.requireNonNull(message, "message must not be null");
        }
    }
}
