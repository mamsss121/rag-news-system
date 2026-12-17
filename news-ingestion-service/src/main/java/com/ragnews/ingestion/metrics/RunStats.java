package com.ragnews.ingestion.metrics;

import com.ragnews.common.model.Sentiment;

/** Counters collected while one source is ingested. Not thread-safe: one instance per run. */
public class RunStats {

    private final String source;
    private int fetched;
    private int positive;
    private int negative;
    private int neutral;
    private int indexed;
    private int indexFailures;
    private int failedRequests;

    public RunStats(String source) {
        this.source = source;
    }

    public void addFetched(int count) {
        fetched += count;
    }

    public void addSentiment(Sentiment sentiment) {
        switch (sentiment) {
            case POSITIVE -> positive++;
            case NEGATIVE -> negative++;
            case NEUTRAL -> neutral++;
        }
    }

    public void addIndexed(int ok, int failed) {
        indexed += ok;
        indexFailures += failed;
    }

    public void addFailedRequest() {
        failedRequests++;
    }

    public String source() { return source; }
    public int fetched() { return fetched; }
    public int positive() { return positive; }
    public int negative() { return negative; }
    public int neutral() { return neutral; }
    public int indexed() { return indexed; }
    public int indexFailures() { return indexFailures; }
    public int failedRequests() { return failedRequests; }

    @Override
    public String toString() {
        return "fetched=%d positive=%d negative=%d neutral=%d indexed=%d index_failures=%d failed_requests=%d"
                .formatted(fetched, positive, negative, neutral, indexed, indexFailures, failedRequests);
    }
}
