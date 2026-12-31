package com.footyplanner.catalog.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.footyplanner.catalog.application.CatalogQueryService;
import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.FixtureNotFoundException;
import com.footyplanner.catalog.domain.FixtureSearchCriteria;
import com.footyplanner.catalog.domain.FixtureSort;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.FixtureView.TeamView;
import com.footyplanner.catalog.domain.FixtureView.VenueView;
import com.footyplanner.catalog.domain.PageResult;
import com.footyplanner.catalog.domain.RadiusFilter;
import com.footyplanner.catalog.domain.VenuePrecision;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CatalogController.class)
@Import({CatalogApiConfig.class, CatalogExceptionHandler.class, CatalogControllerWebMvcTest.FixedClockConfig.class})
@TestPropertySource(
        properties = {"spring.mvc.problemdetails.enabled=true", "catalog.crests.public-base-url=http://cdn.test/crests"
        })
class CatalogControllerWebMvcTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-08-15T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CatalogQueryService catalogQueryService;

    @Test
    void searchFixturesHappyPathReturns200WithFormattedFixturesAndPagination() throws Exception {
        FixtureView fixture = sampleFixture("7001");
        when(catalogQueryService.searchFixtures(any())).thenReturn(PageResult.of(List.of(fixture), 0, 20, 45));

        mockMvc.perform(get("/api/v1/fixtures")
                        .param("competition", "eng.1")
                        .param("from", "2026-08-15")
                        .param("to", "2026-08-20")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.from").value("2026-08-15"))
                .andExpect(jsonPath("$.to").value("2026-08-20"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(45))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value("7001"))
                .andExpect(jsonPath("$.items[0].comp").value("eng.1"))
                .andExpect(jsonPath("$.items[0].kickoff").value("2026-08-16T15:00:00Z"))
                .andExpect(jsonPath("$.items[0].timeConfirmed").value(true))
                .andExpect(jsonPath("$.items[0].status.state").value("pre"))
                .andExpect(jsonPath("$.items[0].home.name").value("Arsenal"))
                .andExpect(jsonPath("$.items[0].home.crest").value("http://cdn.test/crests/teams/359.png"))
                .andExpect(jsonPath("$.items[0].away.crest").value("https://a.espncdn.com/363.png"))
                .andExpect(jsonPath("$.items[0].score").doesNotExist())
                .andExpect(jsonPath("$.items[0].venue.name").value("Emirates Stadium"))
                .andExpect(jsonPath("$.items[0].venue.precision").value("stadium"));
    }

    @Test
    void searchFixturesWithNoParamsAppliesDefaults() throws Exception {
        when(catalogQueryService.searchFixtures(any())).thenReturn(PageResult.of(List.of(), 0, 50, 0));

        mockMvc.perform(get("/api/v1/fixtures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-08-15"))
                .andExpect(jsonPath("$.to").value("2026-08-29"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));

        verify(catalogQueryService)
                .searchFixtures(new FixtureSearchCriteria(
                        LocalDate.of(2026, 8, 15),
                        LocalDate.of(2026, 8, 29),
                        List.of(),
                        List.of(),
                        null,
                        FixtureSort.KICKOFF_ASC,
                        0,
                        50));
    }

    @Test
    void searchFixturesEmptyRangeReturns200WithEmptyItems() throws Exception {
        when(catalogQueryService.searchFixtures(any())).thenReturn(PageResult.of(List.of(), 0, 50, 0));

        mockMvc.perform(get("/api/v1/fixtures").param("from", "2026-06-01").param("to", "2026-06-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void searchFixturesWhenToBeforeFromReturns400Rfc7807ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/fixtures").param("from", "2026-08-20").param("to", "2026-08-15"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:invalid-query"))
                .andExpect(jsonPath("$.title").value("Invalid fixture query"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.instance").value("/api/v1/fixtures"))
                .andExpect(jsonPath("$.errors[0].field").value("to"));

        verifyNoInteractions(catalogQueryService);
    }

    @Test
    void searchFixturesWhenQueryParamHasWrongTypeReturns400Rfc7807ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/fixtures").param("from", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:invalid-query"))
                .andExpect(jsonPath("$.title").value("Invalid query parameter"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail")
                        .value("Invalid value for parameter 'from': expected an ISO date (YYYY-MM-DD)"))
                .andExpect(jsonPath("$.errors[0].field").value("from"));

        verifyNoInteractions(catalogQueryService);
    }

    @Test
    void getFixtureReturns200WhenFound() throws Exception {
        when(catalogQueryService.getFixture("7001")).thenReturn(sampleFixture("7001"));

        mockMvc.perform(get("/api/v1/fixtures/7001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("7001"))
                .andExpect(jsonPath("$.comp").value("eng.1"));
    }

    @Test
    void getFixtureReturns404Rfc7807ProblemDetailWhenNotFound() throws Exception {
        when(catalogQueryService.getFixture("missing-999")).thenThrow(new FixtureNotFoundException("missing-999"));

        mockMvc.perform(get("/api/v1/fixtures/missing-999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:fixture-not-found"))
                .andExpect(jsonPath("$.title").value("Fixture not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Fixture not found: missing-999"))
                .andExpect(jsonPath("$.instance").value("/api/v1/fixtures/missing-999"));
    }

    @Test
    void listCompetitionsReturns200WithTbcAndResolvedLogo() throws Exception {
        Competition pl = new Competition(
                "eng.1",
                "Premier League",
                "PL",
                "eng",
                true,
                5,
                5,
                "about 5–6 weeks before",
                true,
                true,
                "https://a.espncdn.com/eng.1.png",
                "competitions/eng.1.png",
                1);
        when(catalogQueryService.listActiveCompetitions()).thenReturn(List.of(pl));

        mockMvc.perform(get("/api/v1/competitions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competitions.length()").value(1))
                .andExpect(jsonPath("$.competitions[0].slug").value("eng.1"))
                .andExpect(jsonPath("$.competitions[0].groupKey").value("eng"))
                .andExpect(jsonPath("$.competitions[0].tbc.weeks").value(5))
                .andExpect(jsonPath("$.competitions[0].tbc.tv").value(true))
                .andExpect(jsonPath("$.competitions[0].logo").value("http://cdn.test/crests/competitions/eng.1.png"));
    }

    @Test
    void searchFixturesWithSpatialParamsBindsAndSerializesDistanceKm() throws Exception {
        FixtureView fixture = sampleFixture("7001", 5.4);
        when(catalogQueryService.searchFixtures(any())).thenReturn(PageResult.of(List.of(fixture), 0, 50, 1));

        mockMvc.perform(get("/api/v1/fixtures")
                        .param("lat", "51.5074")
                        .param("lng", "-0.1278")
                        .param("radiusKm", "25")
                        .param("minLat", "51.2")
                        .param("minLng", "-0.5")
                        .param("maxLat", "51.8")
                        .param("maxLng", "0.3")
                        .param("sort", "distance_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("7001"))
                .andExpect(jsonPath("$.items[0].distanceKm").value(5.4));

        verify(catalogQueryService)
                .searchFixtures(new FixtureSearchCriteria(
                        LocalDate.of(2026, 8, 15),
                        LocalDate.of(2026, 8, 29),
                        List.of(),
                        List.of(),
                        null,
                        FixtureSort.DISTANCE_ASC,
                        0,
                        50,
                        new RadiusFilter(51.5074, -0.1278, 25.0),
                        new BoundingBox(51.2, -0.5, 51.8, 0.3)));
    }

    @Test
    void searchFixturesWithInvalidSpatialParamsReturns400Rfc7807ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/fixtures").param("lat", "51.5").param("lng", "-0.1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:invalid-query"))
                .andExpect(jsonPath("$.errors[0].field").value("radiusKm"));

        mockMvc.perform(get("/api/v1/fixtures").param("sort", "distance_asc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:invalid-query"))
                .andExpect(jsonPath("$.errors[0].field").value("sort"));

        mockMvc.perform(get("/api/v1/fixtures").param("lat", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:footyplanner:problem:invalid-query"))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'lat': expected a number"))
                .andExpect(jsonPath("$.errors[0].field").value("lat"));

        verifyNoInteractions(catalogQueryService);
    }

    @Test
    void unknownEndpointReturns404Rfc7807ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value("/api/v1/does-not-exist"));
    }

    private static FixtureView sampleFixture(String id) {
        return sampleFixture(id, null);
    }

    private static FixtureView sampleFixture(String id, Double distanceKm) {
        return new FixtureView(
                id,
                "eng.1",
                Instant.parse("2026-08-16T15:00:00Z"),
                true,
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                "Sun, Aug 16 at 3:00 PM",
                new TeamView("359", "Arsenal", "Arsenal", "ARS", "teams/359.png", "https://a.espncdn.com/359.png"),
                new TeamView("363", "Chelsea", "Chelsea", "CHE", null, "https://a.espncdn.com/363.png"),
                null,
                null,
                new VenueView("Emirates Stadium", "London", "England", 51.5549, -0.1084, VenuePrecision.STADIUM),
                false,
                "https://www.espn.com/soccer/match/_/gameId/" + id,
                distanceKm);
    }
}
