package com.footyplanner.catalog.domain;

import com.footyplanner.catalog.domain.InvalidFixtureQueryException.QueryViolation;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public record FixtureSearchCriteria(
        LocalDate from,
        LocalDate to,
        List<String> competitions,
        List<FixtureStatusState> statuses,
        String query,
        FixtureSort sort,
        int page,
        int size) {

    public static final int DEFAULT_RANGE_DAYS = 14;
    public static final int MAX_RANGE_DAYS = 90;
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 200;

    public FixtureSearchCriteria {
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        competitions = List.copyOf(Objects.requireNonNull(competitions, "competitions must not be null"));
        statuses = List.copyOf(Objects.requireNonNull(statuses, "statuses must not be null"));
        Objects.requireNonNull(sort, "sort must not be null");
    }

    public static FixtureSearchCriteria of(
            LocalDate from,
            LocalDate to,
            List<String> competitions,
            List<String> statuses,
            String query,
            String sort,
            Integer page,
            Integer size,
            LocalDate today) {
        Objects.requireNonNull(today, "today must not be null");

        LocalDate resolvedFrom;
        LocalDate resolvedTo;
        if (from == null && to == null) {
            resolvedFrom = today;
            resolvedTo = today.plusDays(DEFAULT_RANGE_DAYS);
        } else if (from != null && to == null) {
            resolvedFrom = from;
            resolvedTo = from.plusDays(DEFAULT_RANGE_DAYS);
        } else if (from == null) {
            resolvedFrom = to.minusDays(DEFAULT_RANGE_DAYS);
            resolvedTo = to;
        } else {
            resolvedFrom = from;
            resolvedTo = to;
        }

        List<QueryViolation> violations = new ArrayList<>();

        if (resolvedFrom.isAfter(resolvedTo)) {
            violations.add(new QueryViolation("to", "must not be before 'from'"));
        } else if (ChronoUnit.DAYS.between(resolvedFrom, resolvedTo) > MAX_RANGE_DAYS) {
            violations.add(new QueryViolation("to", "date range must not exceed " + MAX_RANGE_DAYS + " days"));
        }

        int resolvedPage = page == null ? DEFAULT_PAGE : page;
        if (resolvedPage < 0) {
            violations.add(new QueryViolation("page", "must be greater than or equal to 0"));
        }

        int resolvedSize = size == null ? DEFAULT_SIZE : size;
        if (resolvedSize < 1 || resolvedSize > MAX_SIZE) {
            violations.add(new QueryViolation("size", "must be between 1 and " + MAX_SIZE));
        }

        FixtureSort resolvedSort = FixtureSort.KICKOFF_ASC;
        try {
            resolvedSort = FixtureSort.fromParam(sort);
        } catch (IllegalArgumentException e) {
            violations.add(new QueryViolation("sort", e.getMessage()));
        }

        LinkedHashSet<FixtureStatusState> resolvedStatuses = new LinkedHashSet<>();
        if (statuses != null) {
            for (String rawStatus : statuses) {
                if (rawStatus == null || rawStatus.isBlank()) {
                    continue;
                }
                String normalized = rawStatus.trim().toLowerCase(Locale.ROOT);
                try {
                    resolvedStatuses.add(FixtureStatusState.fromDb(normalized));
                } catch (IllegalArgumentException e) {
                    violations.add(new QueryViolation(
                            "status", "invalid status '" + rawStatus + "'; expected one of: pre, in, post"));
                }
            }
        }

        if (!violations.isEmpty()) {
            throw new InvalidFixtureQueryException(violations);
        }

        LinkedHashSet<String> resolvedCompetitions = new LinkedHashSet<>();
        if (competitions != null) {
            for (String slug : competitions) {
                if (slug != null && !slug.isBlank()) {
                    resolvedCompetitions.add(slug.trim());
                }
            }
        }

        String resolvedQuery = (query == null || query.isBlank()) ? null : query.trim();

        return new FixtureSearchCriteria(
                resolvedFrom,
                resolvedTo,
                List.copyOf(resolvedCompetitions),
                List.copyOf(resolvedStatuses),
                resolvedQuery,
                resolvedSort,
                resolvedPage,
                resolvedSize);
    }

    public Instant fromInclusive() {
        return from.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public Instant toExclusive() {
        return to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public long offset() {
        return (long) page * size;
    }
}
