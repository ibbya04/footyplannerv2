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
        int size,
        RadiusFilter radius,
        BoundingBox viewport) {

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

    public FixtureSearchCriteria(
            LocalDate from,
            LocalDate to,
            List<String> competitions,
            List<FixtureStatusState> statuses,
            String query,
            FixtureSort sort,
            int page,
            int size) {
        this(from, to, competitions, statuses, query, sort, page, size, null, null);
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
        return of(
                from,
                to,
                competitions,
                statuses,
                query,
                sort,
                page,
                size,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                today);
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
            Double lat,
            Double lng,
            Double radiusKm,
            Double minLat,
            Double minLng,
            Double maxLat,
            Double maxLng,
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

        RadiusFilter resolvedRadius = parseRadius(lat, lng, radiusKm, violations);
        BoundingBox resolvedViewport = parseViewport(minLat, minLng, maxLat, maxLng, violations);

        if (resolvedSort == FixtureSort.DISTANCE_ASC && resolvedRadius == null) {
            violations.add(new QueryViolation("sort", "sort 'distance_asc' requires lat, lng, and radiusKm"));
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
                resolvedSize,
                resolvedRadius,
                resolvedViewport);
    }

    private static RadiusFilter parseRadius(Double lat, Double lng, Double radiusKm, List<QueryViolation> violations) {
        boolean anyPresent = lat != null || lng != null || radiusKm != null;
        if (!anyPresent) {
            return null;
        }

        boolean allPresent = lat != null && lng != null && radiusKm != null;
        if (!allPresent) {
            violations.add(new QueryViolation("radiusKm", "lat, lng, and radiusKm must all be provided together"));
            return null;
        }

        boolean valid = true;
        if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
            violations.add(new QueryViolation("lat", "must be between -90 and 90"));
            valid = false;
        }
        if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
            violations.add(new QueryViolation("lng", "must be between -180 and 180"));
            valid = false;
        }
        if (!Double.isFinite(radiusKm) || radiusKm <= 0.0 || radiusKm > RadiusFilter.MAX_RADIUS_KM) {
            violations.add(new QueryViolation(
                    "radiusKm", "must be greater than 0 and at most " + (int) RadiusFilter.MAX_RADIUS_KM));
            valid = false;
        }

        return valid ? new RadiusFilter(lat, lng, radiusKm) : null;
    }

    private static BoundingBox parseViewport(
            Double minLat, Double minLng, Double maxLat, Double maxLng, List<QueryViolation> violations) {
        boolean anyPresent = minLat != null || minLng != null || maxLat != null || maxLng != null;
        if (!anyPresent) {
            return null;
        }

        boolean allPresent = minLat != null && minLng != null && maxLat != null && maxLng != null;
        if (!allPresent) {
            violations.add(
                    new QueryViolation("minLat", "minLat, minLng, maxLat, and maxLng must all be provided together"));
            return null;
        }

        boolean valid = true;
        boolean latValid = true;
        if (!Double.isFinite(minLat) || minLat < -90.0 || minLat > 90.0) {
            violations.add(new QueryViolation("minLat", "must be between -90 and 90"));
            latValid = false;
        }
        if (!Double.isFinite(maxLat) || maxLat < -90.0 || maxLat > 90.0) {
            violations.add(new QueryViolation("maxLat", "must be between -90 and 90"));
            latValid = false;
        }
        if (latValid && minLat > maxLat) {
            violations.add(new QueryViolation("maxLat", "must not be less than 'minLat'"));
            latValid = false;
        }

        boolean lngValid = true;
        if (!Double.isFinite(minLng) || minLng < -180.0 || minLng > 180.0) {
            violations.add(new QueryViolation("minLng", "must be between -180 and 180"));
            lngValid = false;
        }
        if (!Double.isFinite(maxLng) || maxLng < -180.0 || maxLng > 180.0) {
            violations.add(new QueryViolation("maxLng", "must be between -180 and 180"));
            lngValid = false;
        }
        if (lngValid && minLng > maxLng) {
            violations.add(new QueryViolation("maxLng", "must not be less than 'minLng'"));
            lngValid = false;
        }

        valid = latValid && lngValid;
        return valid ? new BoundingBox(minLat, minLng, maxLat, maxLng) : null;
    }

    public boolean hasSpatialFilter() {
        return radius != null || viewport != null;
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
