package com.footyplanner.catalog.domain;

import java.util.List;
import java.util.Optional;

public interface CompetitionRepository {

    List<Competition> findAllActive();

    Optional<Competition> findBySlug(String slug);

    void updateEspnLogoUrl(String slug, String espnLogoUrl);

    List<Competition> findPendingCrest(int limit, int maxAttempts);

    void recordCrestSuccess(String slug, String crestKey);

    void recordCrestMiss(String slug);
}
