package com.footyplanner.catalog.domain;

import java.util.List;
import java.util.Optional;

public interface TeamRepository {

    void upsert(Team team);

    Optional<Team> findByEspnId(String espnId);

    List<Team> findPendingCrest(int limit, int maxAttempts);

    void recordCrestSuccess(String espnId, String crestKey);

    void recordCrestMiss(String espnId);
}
