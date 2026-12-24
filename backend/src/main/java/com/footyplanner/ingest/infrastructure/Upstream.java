package com.footyplanner.ingest.infrastructure;

/**
 * Named external HTTP upstreams protected by independent Resilience4j policies (ADR 0011).
 */
enum Upstream {
    ESPN("espn"),
    PHOTON("photon"),
    CRESTS("crests");

    private final String instanceName;

    Upstream(String instanceName) {
        this.instanceName = instanceName;
    }

    String instanceName() {
        return instanceName;
    }
}
