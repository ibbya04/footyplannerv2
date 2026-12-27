package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.footyplanner.ingest.application.CrestSyncService;
import com.footyplanner.ingest.application.LiveRefreshOrchestrator;
import com.footyplanner.ingest.application.SweepOrchestrator;
import com.footyplanner.ingest.application.VenueGeocodingService;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskSchedulingProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.TaskScheduler;

/**
 * Verifies {@code ingest.scheduling.enabled} kill-switch behavior, YAML property binding,
 * and the 4-thread {@link TaskScheduler} configuration from {@code application.yml} (ADR 0012).
 */
class IngestSchedulingConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(IngestSchedulingConfig.class, IngestScheduler.class, IngestClockConfig.class)
            .withBean(SweepOrchestrator.class, () -> mock(SweepOrchestrator.class))
            .withBean(LiveRefreshOrchestrator.class, () -> mock(LiveRefreshOrchestrator.class))
            .withBean(VenueGeocodingService.class, () -> mock(VenueGeocodingService.class))
            .withBean(CrestSyncService.class, () -> mock(CrestSyncService.class))
            .withInitializer(context -> {
                try {
                    List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                            .load("application", new ClassPathResource("application.yml"));
                    sources.forEach(source ->
                            context.getEnvironment().getPropertySources().addLast(source));
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to load application.yml", e);
                }
            });

    @Test
    void doesNotLoadSchedulerBeansWhenDisabled() {
        contextRunner.withPropertyValues("ingest.scheduling.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(IngestSchedulingConfig.class);
            assertThat(context).doesNotHaveBean(IngestScheduler.class);
        });
    }

    @Test
    void bindsSchedulingPropertiesAndFourThreadTaskSchedulerWhenEnabled() {
        contextRunner.withPropertyValues("ingest.scheduling.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IngestSchedulingConfig.class);
            assertThat(context).hasSingleBean(IngestScheduler.class);
            assertThat(context).hasSingleBean(TaskScheduler.class);

            TaskSchedulingProperties taskProps = context.getBean(TaskSchedulingProperties.class);
            assertThat(taskProps.getPool().getSize()).isEqualTo(4);
            assertThat(taskProps.getThreadNamePrefix()).isEqualTo("ingest-sched-");
            assertThat(taskProps.getShutdown().isAwaitTermination()).isTrue();

            IngestSchedulingProperties props = context.getBean(IngestSchedulingProperties.class);
            assertThat(props.sweep().fixedDelay()).isEqualTo(Duration.ofMinutes(1));
            assertThat(props.sweep().batchSize()).isEqualTo(5);
            assertThat(props.sweep().monthsAhead()).isEqualTo(2);
            assertThat(props.sweep().currentMonthRefresh()).isEqualTo(Duration.ofHours(3));
            assertThat(props.sweep().nextMonthRefresh()).isEqualTo(Duration.ofHours(12));
            assertThat(props.sweep().futureMonthRefresh()).isEqualTo(Duration.ofHours(24));
            assertThat(props.sweep().errorBackoffBase()).isEqualTo(Duration.ofMinutes(15));
            assertThat(props.sweep().errorBackoffMax()).isEqualTo(Duration.ofHours(6));

            assertThat(props.liveRefresh().fixedDelay()).isEqualTo(Duration.ofMinutes(1));

            assertThat(props.geocode().fixedDelay()).isEqualTo(Duration.ofMinutes(2));
            assertThat(props.geocode().batchSize()).isEqualTo(10);
            assertThat(props.geocode().maxAttempts()).isEqualTo(5);

            assertThat(props.crestSync().fixedDelay()).isEqualTo(Duration.ofMinutes(2));
            assertThat(props.crestSync().batchSize()).isEqualTo(20);
            assertThat(props.crestSync().maxAttempts()).isEqualTo(5);
        });
    }
}
