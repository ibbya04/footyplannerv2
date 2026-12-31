package com.footyplanner.ingest.api;

import com.footyplanner.catalog.api.CatalogStatusApi;
import com.footyplanner.catalog.api.CatalogStatusDto;
import com.footyplanner.ingest.application.IngestStatus;
import com.footyplanner.ingest.application.IngestStatusService;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class IngestStatusController {

    private final IngestStatusService ingestStatusService;
    private final CatalogStatusApi catalogStatusApi;

    public IngestStatusController(IngestStatusService ingestStatusService, CatalogStatusApi catalogStatusApi) {
        this.ingestStatusService = Objects.requireNonNull(ingestStatusService, "ingestStatusService must not be null");
        this.catalogStatusApi = Objects.requireNonNull(catalogStatusApi, "catalogStatusApi must not be null");
    }

    @GetMapping("/status")
    public StatusResponse getStatus() {
        IngestStatus ingestStatus = ingestStatusService.getStatus();
        CatalogStatusDto catalogStatus = catalogStatusApi.getStatus();
        return StatusResponse.from(ingestStatus, catalogStatus);
    }
}
