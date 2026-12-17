package com.ragnews.ingestion.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Tunables of the ingestion service, bound from {@code ingestion.*}.
 *
 * @param runOnStartup run every source once at startup, in addition to its schedule
 * @param http         HTTP client timeouts
 * @param retry        retry policy for failed API calls
 * @param sentiment    sentiment classification settings
 * @param metrics      metrics file settings
 */
@ConfigurationProperties(prefix = "ingestion")
public record IngestionProperties(
        boolean runOnStartup,
        Http http,
        Retry retry,
        Sentiment sentiment,
        Metrics metrics) {

    public IngestionProperties {
        http = http == null ? new Http(null, null) : http;
        retry = retry == null ? new Retry(0, null, 0) : retry;
        sentiment = sentiment == null ? new Sentiment(0) : sentiment;
        metrics = metrics == null ? new Metrics(null) : metrics;
    }

    public record Http(Duration connectTimeout, Duration readTimeout) {
        public Http {
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(10) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(30) : readTimeout;
        }
    }

    /**
     * @param maxAttempts    total attempts including the first one
     * @param initialBackoff wait before the first retry
     * @param multiplier     backoff growth factor between retries
     */
    public record Retry(int maxAttempts, Duration initialBackoff, double multiplier) {
        public Retry {
            maxAttempts = maxAttempts <= 0 ? 3 : maxAttempts;
            initialBackoff = initialBackoff == null ? Duration.ofSeconds(2) : initialBackoff;
            multiplier = multiplier < 1 ? 2.0 : multiplier;
        }
    }

    /** @param threshold minimum absolute lexicon score for a non-neutral label */
    public record Sentiment(int threshold) {
        public Sentiment {
            threshold = threshold <= 0 ? 2 : threshold;
        }
    }

    public record Metrics(Path file) {
        public Metrics {
            file = file == null ? Path.of("data", "metrics.json") : file;
        }
    }
}
