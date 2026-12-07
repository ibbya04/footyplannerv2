package com.footyplanner.catalog.domain;

import java.util.List;
import java.util.Optional;

public interface CompetitionRepository {

    List<Competition> findAllActive();

    Optional<Competition> findBySlug(String slug);
}
