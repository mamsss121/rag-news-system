package com.ragnews.ingestion.metrics;

import com.ragnews.common.model.Sentiment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsRecorderTest {

    private final Clock clock = Clock.fixed(Instant.parse("2025-01-15T08:00:00Z"), ZoneOffset.UTC);

    @Test
    void writesSnakeCaseTotalsAndKeepsThemAcrossRestarts(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("metrics.json");

        RunStats run = new RunStats("NewsAPI");
        run.addFetched(3);
        run.addSentiment(Sentiment.POSITIVE);
        run.addSentiment(Sentiment.NEGATIVE);
        run.addSentiment(Sentiment.NEUTRAL);
        run.addIndexed(3, 0);
        new MetricsRecorder(file, clock).record(run);

        String json = Files.readString(file);
        assertThat(json).contains("\"total_fetched\" : 3", "\"positive_count\" : 1", "\"negative_count\" : 1",
                "\"neutral_count\" : 1", "\"failed_requests\" : 0", "\"last_updated\" : \"2025-01-15T08:00:00Z\"");

        RunStats failed = new RunStats("NewsAPI");
        failed.addFailedRequest();
        MetricsSnapshot afterRestart = new MetricsRecorder(file, clock).record(failed);

        assertThat(afterRestart.totalFetched()).isEqualTo(3);
        assertThat(afterRestart.failedRequests()).isEqualTo(1);
        assertThat(afterRestart.sources().get("NewsAPI").runs()).isEqualTo(2);
    }
}
