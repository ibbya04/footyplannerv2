package com.footyplanner.ingest.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring scheduling for the {@code ingest} module when {@code ingest.scheduling.enabled=true}.
 * Guarded by a property so tests never fire background ticks unexpectedly (ADR 0012).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "ingest.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(IngestSchedulingProperties.class)
class IngestSchedulingConfig {}
