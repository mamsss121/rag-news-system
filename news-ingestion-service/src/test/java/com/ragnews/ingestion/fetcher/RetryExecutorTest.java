package com.ragnews.ingestion.fetcher;

import com.ragnews.ingestion.config.IngestionProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryExecutorTest {

    private final List<Long> sleeps = new ArrayList<>();
    private final RetryExecutor retry = new RetryExecutor(
            new IngestionProperties.Retry(3, Duration.ofMillis(100), 2.0), sleeps::add);

    @Test
    void retriesRetryableFailuresWithExponentialBackoff() {
        AtomicInteger calls = new AtomicInteger();
        String result = retry.execute("op", () -> {
            if (calls.incrementAndGet() < 3) throw new FetchException("HTTP 503", true, null);
            return "ok";
        }, e -> e instanceof FetchException fe && fe.retryable());

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
        assertThat(sleeps).containsExactly(100L, 200L);
    }

    @Test
    void givesUpAfterMaxAttempts() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.execute("op", () -> {
            calls.incrementAndGet();
            throw new FetchException("HTTP 503", true, null);
        }, e -> true)).hasMessage("HTTP 503");
        assertThat(calls).hasValue(3);
    }

    @Test
    void doesNotRetryClientErrors() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.execute("op", () -> {
            calls.incrementAndGet();
            throw new FetchException("HTTP 401", false, null);
        }, e -> e instanceof FetchException fe && fe.retryable())).hasMessage("HTTP 401");
        assertThat(calls).hasValue(1);
        assertThat(sleeps).isEmpty();
    }
}
