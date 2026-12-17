package com.ragnews.ingestion.metrics;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * Cumulative ingestion metrics as written to {@code metrics.json} (snake_case keys).
 * The top-level counters are the required ones; {@code sources} breaks them down per source.
 */
@JsonPropertyOrder({"total_fetched", "positive_count", "negative_count", "neutral_count",
        "failed_requests", "total_indexed", "index_failures", "last_updated", "sources"})
public record MetricsSnapshot(
        long totalFetched,
        long positiveCount,
        long negativeCount,
        long neutralCount,
        long failedRequests,
        long totalIndexed,
        long indexFailures,
        Instant lastUpdated,
        Map<String, SourceMetrics> sources) {

    public static MetricsSnapshot empty() {
        return new MetricsSnapshot(0, 0, 0, 0, 0, 0, 0, null, new TreeMap<>());
    }

    public MetricsSnapshot plus(RunStats run, Instant now) {
        Map<String, SourceMetrics> bySource = new TreeMap<>(sources == null ? Map.of() : sources);
        bySource.merge(run.source(), SourceMetrics.of(run, now), SourceMetrics::plus);
        return new MetricsSnapshot(
                totalFetched + run.fetched(),
                positiveCount + run.positive(),
                negativeCount + run.negative(),
                neutralCount + run.neutral(),
                failedRequests + run.failedRequests(),
                totalIndexed + run.indexed(),
                indexFailures + run.indexFailures(),
                now,
                bySource);
    }

    @JsonPropertyOrder({"total_fetched", "positive_count", "negative_count", "neutral_count",
            "failed_requests", "total_indexed", "index_failures", "runs", "last_run"})
    public record SourceMetrics(
            long totalFetched,
            long positiveCount,
            long negativeCount,
            long neutralCount,
            long failedRequests,
            long totalIndexed,
            long indexFailures,
            long runs,
            Instant lastRun) {

        static SourceMetrics of(RunStats run, Instant now) {
            return new SourceMetrics(run.fetched(), run.positive(), run.negative(), run.neutral(),
                    run.failedRequests(), run.indexed(), run.indexFailures(), 1, now);
        }

        SourceMetrics plus(SourceMetrics o) {
            return new SourceMetrics(totalFetched + o.totalFetched, positiveCount + o.positiveCount,
                    negativeCount + o.negativeCount, neutralCount + o.neutralCount,
                    failedRequests + o.failedRequests, totalIndexed + o.totalIndexed,
                    indexFailures + o.indexFailures, runs + o.runs, o.lastRun);
        }
    }
}
