package com.footyplanner.ingest.domain;

import java.util.List;

/**
 * Outbound port owned by {@code ingest} for reading pending crest targets from {@code catalog}
 * and persisting crest sync outcomes (ADR 0007, ADR 0008, ADR 0010).
 */
public interface CrestCatalogPort {

    List<PendingCrest> findPendingCrests(int limit, int maxAttempts);

    void recordCrestSuccess(CrestTargetType targetType, String entityId, String crestKey);

    void recordCrestMiss(CrestTargetType targetType, String entityId);
}
