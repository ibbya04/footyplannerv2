package com.footyplanner.ingest.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.footyplanner.catalog.api.CatalogStatusApi;
import com.footyplanner.catalog.api.CatalogStatusDto;
import com.footyplanner.ingest.application.IngestStatus;
import com.footyplanner.ingest.application.IngestStatusService;
import com.footyplanner.ingest.domain.IngestQueueSummary;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IngestStatusController.class)
class IngestStatusControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IngestStatusService ingestStatusService;

    @MockitoBean
    private CatalogStatusApi catalogStatusApi;

    @Test
    void getStatusReturnsFullStatusIncludingLastRunErrorMessageQueueAndCatalog() throws Exception {
        IngestRun lastRun = new IngestRun(
                42L,
                IngestRunType.SWEEP,
                "eng.1/2026-08",
                Instant.parse("2026-08-15T10:00:00Z"),
                Instant.parse("2026-08-15T10:00:04Z"),
                IngestRunStatus.ERROR,
                12,
                3,
                1,
                2,
                "Upstream HTTP 503");

        when(ingestStatusService.getStatus())
                .thenReturn(new IngestStatus(lastRun, new IngestQueueSummary(180, 5, 1, 12)));
        when(catalogStatusApi.getStatus()).thenReturn(new CatalogStatusDto(26, 1420, 310, 298, 412, 390));

        mockMvc.perform(get("/api/v1/status"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.lastRun.runType").value("sweep"))
                .andExpect(jsonPath("$.lastRun.status").value("error"))
                .andExpect(jsonPath("$.lastRun.startedAt").value("2026-08-15T10:00:00Z"))
                .andExpect(jsonPath("$.lastRun.finishedAt").value("2026-08-15T10:00:04Z"))
                .andExpect(jsonPath("$.lastRun.fixturesUpserted").value(12))
                .andExpect(jsonPath("$.lastRun.changesDetected").value(3))
                .andExpect(jsonPath("$.lastRun.venuesGeocoded").value(1))
                .andExpect(jsonPath("$.lastRun.crestsCopied").value(2))
                .andExpect(jsonPath("$.lastRun.errorMessage").value("Upstream HTTP 503"))
                .andExpect(jsonPath("$.queue.total").value(180))
                .andExpect(jsonPath("$.queue.due").value(5))
                .andExpect(jsonPath("$.queue.errored").value(1))
                .andExpect(jsonPath("$.queue.neverFetched").value(12))
                .andExpect(jsonPath("$.catalog.activeCompetitions").value(26))
                .andExpect(jsonPath("$.catalog.fixtures").value(1420))
                .andExpect(jsonPath("$.catalog.venuesTotal").value(310))
                .andExpect(jsonPath("$.catalog.venuesGeocoded").value(298))
                .andExpect(jsonPath("$.catalog.teamsTotal").value(412))
                .andExpect(jsonPath("$.catalog.teamsWithCrest").value(390));
    }

    @Test
    void getStatusReturnsNullLastRunAndZeroCountsWhenNoHistoryExists() throws Exception {
        when(ingestStatusService.getStatus()).thenReturn(new IngestStatus(null, new IngestQueueSummary(0, 0, 0, 0)));
        when(catalogStatusApi.getStatus()).thenReturn(new CatalogStatusDto(26, 0, 0, 0, 0, 0));

        mockMvc.perform(get("/api/v1/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastRun").doesNotExist())
                .andExpect(jsonPath("$.queue.total").value(0))
                .andExpect(jsonPath("$.catalog.activeCompetitions").value(26))
                .andExpect(jsonPath("$.catalog.fixtures").value(0));
    }
}
