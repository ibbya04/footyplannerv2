package com.footyplanner.catalog.domain;

import java.util.Optional;

public interface TeamRepository {

    void upsert(Team team);

    Optional<Team> findByEspnId(String espnId);
}
