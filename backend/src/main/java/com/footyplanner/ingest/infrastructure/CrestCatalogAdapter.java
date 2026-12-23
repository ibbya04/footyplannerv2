package com.footyplanner.ingest.infrastructure;

import com.footyplanner.catalog.api.CatalogEnrichmentApi;
import com.footyplanner.catalog.api.CrestTargetTypeDto;
import com.footyplanner.ingest.domain.CrestCatalogPort;
import com.footyplanner.ingest.domain.CrestTargetType;
import com.footyplanner.ingest.domain.PendingCrest;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Outbound adapter bridging {@code ingest.domain.CrestCatalogPort}
 * to {@code catalog.api.CatalogEnrichmentApi} (ADR 0010).
 */
@Component
class CrestCatalogAdapter implements CrestCatalogPort {

    private final CatalogEnrichmentApi catalogEnrichmentApi;

    CrestCatalogAdapter(CatalogEnrichmentApi catalogEnrichmentApi) {
        this.catalogEnrichmentApi = catalogEnrichmentApi;
    }

    @Override
    public List<PendingCrest> findPendingCrests(int limit, int maxAttempts) {
        return catalogEnrichmentApi.findPendingCrests(limit, maxAttempts).stream()
                .map(dto -> new PendingCrest(toDomainType(dto.targetType()), dto.entityId(), dto.espnLogoUrl()))
                .toList();
    }

    @Override
    public void recordCrestSuccess(CrestTargetType targetType, String entityId, String crestKey) {
        Objects.requireNonNull(targetType, "targetType must not be null");
        catalogEnrichmentApi.recordCrestSuccess(toDtoType(targetType), entityId, crestKey);
    }

    @Override
    public void recordCrestMiss(CrestTargetType targetType, String entityId) {
        Objects.requireNonNull(targetType, "targetType must not be null");
        catalogEnrichmentApi.recordCrestMiss(toDtoType(targetType), entityId);
    }

    private static CrestTargetType toDomainType(CrestTargetTypeDto dto) {
        return switch (dto) {
            case COMPETITION -> CrestTargetType.COMPETITION;
            case TEAM -> CrestTargetType.TEAM;
        };
    }

    private static CrestTargetTypeDto toDtoType(CrestTargetType type) {
        return switch (type) {
            case COMPETITION -> CrestTargetTypeDto.COMPETITION;
            case TEAM -> CrestTargetTypeDto.TEAM;
        };
    }
}
