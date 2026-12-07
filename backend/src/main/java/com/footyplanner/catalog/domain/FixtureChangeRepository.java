package com.footyplanner.catalog.domain;

import java.util.List;

public interface FixtureChangeRepository {

    FixtureChange append(String fixtureEspnId, String changeType, String oldValue, String newValue);

    List<FixtureChange> findByFixtureEspnId(String fixtureEspnId);
}
