package com.footyplanner.catalog.domain;

import java.util.Optional;

public interface FixtureQueryRepository {

    PageResult<FixtureView> search(FixtureSearchCriteria criteria);

    Optional<FixtureView> findById(String espnId);
}
