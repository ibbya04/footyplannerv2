package com.footyplanner.catalog.api;

import com.footyplanner.catalog.application.CatalogQueryService;
import com.footyplanner.catalog.domain.FixtureSearchCriteria;
import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.PageResult;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private final CatalogQueryService catalogQueryService;
    private final CrestUrlResolver crestUrlResolver;
    private final Clock clock;

    public CatalogController(
            CatalogQueryService catalogQueryService,
            CrestUrlResolver crestUrlResolver,
            ObjectProvider<Clock> clockProvider) {
        this.catalogQueryService = Objects.requireNonNull(catalogQueryService, "catalogQueryService must not be null");
        this.crestUrlResolver = Objects.requireNonNull(crestUrlResolver, "crestUrlResolver must not be null");
        this.clock = clockProvider.getIfAvailable(Clock::systemUTC);
    }

    @GetMapping("/competitions")
    public CompetitionsResponse listCompetitions() {
        List<CompetitionResponse> competitions = catalogQueryService.listActiveCompetitions().stream()
                .map(c -> CompetitionResponse.from(c, crestUrlResolver))
                .toList();
        return new CompetitionsResponse(competitions);
    }

    @GetMapping("/fixtures")
    public FixturesPageResponse searchFixtures(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "competition", required = false) List<String> competitions,
            @RequestParam(name = "status", required = false) List<String> statuses,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "lat", required = false) Double lat,
            @RequestParam(name = "lng", required = false) Double lng,
            @RequestParam(name = "radiusKm", required = false) Double radiusKm,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "minLng", required = false) Double minLng,
            @RequestParam(name = "maxLat", required = false) Double maxLat,
            @RequestParam(name = "maxLng", required = false) Double maxLng) {
        LocalDate today = LocalDate.now(clock);
        FixtureSearchCriteria criteria = FixtureSearchCriteria.of(
                from,
                to,
                competitions,
                statuses,
                query,
                sort,
                page,
                size,
                lat,
                lng,
                radiusKm,
                minLat,
                minLng,
                maxLat,
                maxLng,
                today);

        PageResult<FixtureView> result = catalogQueryService.searchFixtures(criteria);
        List<FixtureResponse> items = result.items().stream()
                .map(view -> FixtureResponse.from(view, crestUrlResolver))
                .toList();

        return new FixturesPageResponse(
                criteria.from(),
                criteria.to(),
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages());
    }

    @GetMapping("/fixtures/{id}")
    public FixtureResponse getFixture(@PathVariable String id) {
        FixtureView view = catalogQueryService.getFixture(id);
        return FixtureResponse.from(view, crestUrlResolver);
    }
}
