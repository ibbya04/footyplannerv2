package com.footyplanner.catalog.application;

import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.FixtureNotFoundException;
import com.footyplanner.catalog.domain.FixtureQueryRepository;
import com.footyplanner.catalog.domain.FixtureSearchCriteria;
import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.PageResult;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CatalogQueryService {

    private final CompetitionRepository competitionRepository;
    private final FixtureQueryRepository fixtureQueryRepository;

    public CatalogQueryService(
            CompetitionRepository competitionRepository, FixtureQueryRepository fixtureQueryRepository) {
        this.competitionRepository =
                Objects.requireNonNull(competitionRepository, "competitionRepository must not be null");
        this.fixtureQueryRepository =
                Objects.requireNonNull(fixtureQueryRepository, "fixtureQueryRepository must not be null");
    }

    public List<Competition> listActiveCompetitions() {
        return competitionRepository.findAllActive();
    }

    public PageResult<FixtureView> searchFixtures(FixtureSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");
        return fixtureQueryRepository.search(criteria);
    }

    public FixtureView getFixture(String fixtureId) {
        Objects.requireNonNull(fixtureId, "fixtureId must not be null");
        return fixtureQueryRepository.findById(fixtureId).orElseThrow(() -> new FixtureNotFoundException(fixtureId));
    }
}
