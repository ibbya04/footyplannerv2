package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.application.SweepPolicy;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ingest.scheduling")
record IngestSchedulingProperties(
        Boolean enabled, Sweep sweep, LiveRefresh liveRefresh, Geocode geocode, CrestSync crestSync) {

    IngestSchedulingProperties {
        enabled = enabled == null ? Boolean.TRUE : enabled;
        sweep = sweep == null ? new Sweep(null, null, null, null, null, null, null, null) : sweep;
        liveRefresh = liveRefresh == null ? new LiveRefresh(null) : liveRefresh;
        geocode = geocode == null ? new Geocode(null, null, null) : geocode;
        crestSync = crestSync == null ? new CrestSync(null, null, null) : crestSync;
    }

    record Sweep(
            Duration fixedDelay,
            Integer batchSize,
            Integer monthsAhead,
            Duration currentMonthRefresh,
            Duration nextMonthRefresh,
            Duration futureMonthRefresh,
            Duration errorBackoffBase,
            Duration errorBackoffMax) {

        Sweep {
            fixedDelay = fixedDelay == null ? Duration.ofMinutes(1) : fixedDelay;
            batchSize = batchSize == null ? 5 : batchSize;
            monthsAhead = monthsAhead == null ? 2 : monthsAhead;
            currentMonthRefresh = currentMonthRefresh == null ? Duration.ofHours(3) : currentMonthRefresh;
            nextMonthRefresh = nextMonthRefresh == null ? Duration.ofHours(12) : nextMonthRefresh;
            futureMonthRefresh = futureMonthRefresh == null ? Duration.ofHours(24) : futureMonthRefresh;
            errorBackoffBase = errorBackoffBase == null ? Duration.ofMinutes(15) : errorBackoffBase;
            errorBackoffMax = errorBackoffMax == null ? Duration.ofHours(6) : errorBackoffMax;
        }

        SweepPolicy toPolicy() {
            return new SweepPolicy(
                    batchSize,
                    monthsAhead,
                    currentMonthRefresh,
                    nextMonthRefresh,
                    futureMonthRefresh,
                    errorBackoffBase,
                    errorBackoffMax);
        }
    }

    record LiveRefresh(Duration fixedDelay) {
        LiveRefresh {
            fixedDelay = fixedDelay == null ? Duration.ofMinutes(1) : fixedDelay;
        }
    }

    record Geocode(Duration fixedDelay, Integer batchSize, Integer maxAttempts) {
        Geocode {
            fixedDelay = fixedDelay == null ? Duration.ofMinutes(2) : fixedDelay;
            batchSize = batchSize == null ? 10 : batchSize;
            maxAttempts = maxAttempts == null ? 5 : maxAttempts;
        }
    }

    record CrestSync(Duration fixedDelay, Integer batchSize, Integer maxAttempts) {
        CrestSync {
            fixedDelay = fixedDelay == null ? Duration.ofMinutes(2) : fixedDelay;
            batchSize = batchSize == null ? 20 : batchSize;
            maxAttempts = maxAttempts == null ? 5 : maxAttempts;
        }
    }
}
