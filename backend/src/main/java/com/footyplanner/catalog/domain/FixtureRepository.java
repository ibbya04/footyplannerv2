package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FixtureRepository {

    void upsert(Fixture fixture);

    Optional<Fixture> findByEspnId(String espnId);

    List<Fixture> findByKickoffBetween(Instant from, Instant to);

    List<Fixture> findWithinRadius(double lat, double lng, double radiusMeters, Instant from, Instant to);

    List<Fixture> findWithinViewport(BoundingBox box, Instant from, Instant to);

    List<String> findLiveCompetitionSlugs(Instant asOf);
}
