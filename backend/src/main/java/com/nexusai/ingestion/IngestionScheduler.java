package com.nexusai.ingestion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Switched off in tests, which call the worker directly so results are predictable. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.ingestion.enabled", havingValue = "true", matchIfMissing = true)
public class IngestionScheduler {

    private final IngestionWorker worker;

    public IngestionScheduler(IngestionWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${app.ingestion.delay:5s}")
    void run() {
        worker.processNext();
    }
}
