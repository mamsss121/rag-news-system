package com.ragnews.ingestion.pipeline;

import com.ragnews.common.opensearch.NewsIndexManager;
import com.ragnews.ingestion.config.IngestionProperties;
import com.ragnews.ingestion.config.SourceConfig;
import com.ragnews.ingestion.config.SourcesLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

/**
 * Registers one cron job per configured source, using the source's own {@code schedule}.
 * With {@code ingestion.run-on-startup=true} every source is also ingested once at startup.
 */
@Component
public class IngestionScheduler implements SchedulingConfigurer, ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestionScheduler.class);

    private final SourcesLoader sourcesLoader;
    private final IngestionPipeline pipeline;
    private final IngestionProperties properties;
    private final NewsIndexManager indexManager;

    public IngestionScheduler(SourcesLoader sourcesLoader, IngestionPipeline pipeline,
                              IngestionProperties properties, NewsIndexManager indexManager) {
        this.sourcesLoader = sourcesLoader;
        this.pipeline = pipeline;
        this.properties = properties;
        this.indexManager = indexManager;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(Math.max(1, sourcesLoader.sources().size()));
        scheduler.setThreadNamePrefix("ingest-");
        scheduler.initialize();
        registrar.setTaskScheduler(scheduler);

        for (SourceConfig source : sourcesLoader.sources()) {
            registrar.addCronTask(() -> pipeline.run(source), source.schedule());
            log.info("Scheduled source '{}' with cron '{}'", source.name(), source.schedule());
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.runOnStartup()) return;
        indexManager.ensureIndex();
        log.info("run-on-startup enabled: ingesting all sources now");
        sourcesLoader.sources().forEach(pipeline::run);
    }
}
