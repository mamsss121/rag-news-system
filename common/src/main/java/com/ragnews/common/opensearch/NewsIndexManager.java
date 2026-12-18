package com.ragnews.common.opensearch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.HealthStatus;
import org.opensearch.client.opensearch.generic.Bodies;
import org.opensearch.client.opensearch.generic.Requests;
import org.opensearch.client.opensearch.generic.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/** Creates the k-NN news index from {@code news-index-mapping.json} if it does not exist yet. */
public class NewsIndexManager {

    private static final Logger log = LoggerFactory.getLogger(NewsIndexManager.class);
    private static final String MAPPING_RESOURCE = "/news-index-mapping.json";
    private static final String ALREADY_EXISTS = "resource_already_exists_exception";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final OpenSearchClient client;
    private final String index;
    private final int dimension;
    private final Duration startupTimeout;

    public NewsIndexManager(OpenSearchClient client, String index, int dimension, Duration startupTimeout) {
        this.client = client;
        this.index = index;
        this.dimension = dimension;
        this.startupTimeout = startupTimeout;
    }

    /**
     * Creates the index if it is missing. Waits up to {@code startupTimeout} for OpenSearch to
     * become reachable, so the services can start while OpenSearch is still booting.
     *
     * <p>Both services do this at startup, so the other one may create the index between the check
     * and the create request. That counts as success once the index is ready.
     */
    public void ensureIndex() {
        waitUntilReachable();
        try {
            if (client.indices().exists(e -> e.index(index)).value()) {
                log.info("OpenSearch index '{}' already exists", index);
                return;
            }
            String body = loadMapping().replace("${dimension}", Integer.toString(dimension));
            // The mapping lives in a JSON resource so it is easy to read and review; the generic
            // client sends it as-is instead of rebuilding it with the typed builders.
            try (Response response = client.generic().execute(Requests.builder()
                    .method("PUT")
                    .endpoint("/" + index)
                    .body(Bodies.json(body))
                    .build())) {
                if (response.getStatus() >= 300) {
                    String error = response.getBody().map(b -> new String(b.bodyAsBytes(), StandardCharsets.UTF_8)).orElse("");
                    if (ALREADY_EXISTS.equals(errorType(error))) {
                        waitUntilIndexReady();
                        log.info("OpenSearch index '{}' was created concurrently by another service", index);
                        return;
                    }
                    throw new IllegalStateException("Creating index '" + index + "' failed with HTTP "
                            + response.getStatus() + ": " + error);
                }
            }
            log.info("Created OpenSearch index '{}' with {}-dimensional knn_vector field", index, dimension);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create OpenSearch index '" + index + "'", e);
        }
    }

    private void waitUntilReachable() {
        Instant deadline = Instant.now().plus(startupTimeout);
        long delayMs = 1000;
        while (true) {
            try {
                client.cluster().health(h -> h.waitForStatus(HealthStatus.Yellow).timeout(t -> t.time("5s")));
                return;
            } catch (IOException | RuntimeException e) {
                if (Instant.now().isAfter(deadline)) {
                    throw new IllegalStateException("OpenSearch not reachable after " + startupTimeout.toSeconds()
                            + "s. Is it running? (docker compose up -d opensearch)", e);
                }
                log.info("Waiting for OpenSearch to become available ({}); retrying in {} ms",
                        e.getMessage(), delayMs);
                sleep(delayMs);
                delayMs = Math.min(delayMs * 2, 10_000);
            }
        }
    }

    /** Waits up to {@code startupTimeout} until the index can serve reads and writes. */
    private void waitUntilIndexReady() {
        Instant deadline = Instant.now().plus(startupTimeout);
        while (true) {
            Exception failure = null;
            try {
                boolean timedOut = client.cluster().health(h -> h.index(index)
                        .waitForStatus(HealthStatus.Yellow).timeout(t -> t.time("5s"))).timedOut();
                if (!timedOut) return;
            } catch (IOException | RuntimeException e) {
                failure = e;
            }
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("OpenSearch index '" + index + "' exists but is not ready after "
                        + startupTimeout.toSeconds() + "s", failure);
            }
            sleep(500);
        }
    }

    /** The {@code error.type} of an OpenSearch error response, or an empty string if there is none. */
    private static String errorType(String body) {
        try {
            return JSON.readTree(body).path("error").path("type").asText();
        } catch (JsonProcessingException e) {
            return "";
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for OpenSearch", e);
        }
    }

    public String index() {
        return index;
    }

    private static String loadMapping() throws IOException {
        try (InputStream in = NewsIndexManager.class.getResourceAsStream(MAPPING_RESOURCE)) {
            if (in == null) throw new IOException("Missing classpath resource " + MAPPING_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
