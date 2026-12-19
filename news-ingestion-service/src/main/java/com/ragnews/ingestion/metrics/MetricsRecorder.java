package com.ragnews.ingestion.metrics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ragnews.ingestion.config.IngestionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;

/**
 * Keeps cumulative ingestion metrics and rewrites the metrics JSON file after every run.
 * The file is read back on startup, so totals survive restarts. Writes are atomic
 * (temp file + move), so a reader never sees a half-written file.
 */
@Component
public class MetricsRecorder {

    private static final Logger log = LoggerFactory.getLogger(MetricsRecorder.class);

    private final Path file;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private MetricsSnapshot current;

    @Autowired
    public MetricsRecorder(IngestionProperties properties) {
        this(properties.metrics().file(), Clock.systemUTC());
    }

    public MetricsRecorder(Path file, Clock clock) {
        this.file = file.toAbsolutePath();
        this.clock = clock;
        this.current = load();
    }

    /** Adds one run to the totals and persists the result. */
    public synchronized MetricsSnapshot record(RunStats run) {
        current = current.plus(run, Instant.now(clock));
        try {
            write(current);
        } catch (IOException e) {
            log.error("Could not write metrics file {}: {}", file, e.getMessage());
        }
        return current;
    }

    public synchronized MetricsSnapshot current() {
        return current;
    }

    /** Current metrics in the same JSON format as the metrics file. */
    public String currentAsJson() {
        try {
            return mapper.writeValueAsString(current());
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("Could not serialize metrics", e);
        }
    }

    private MetricsSnapshot load() {
        if (!Files.exists(file)) {
            log.info("No metrics file yet; it will be created at {}", file);
            return MetricsSnapshot.empty();
        }
        try {
            MetricsSnapshot snapshot = mapper.readValue(file.toFile(), MetricsSnapshot.class);
            log.info("Loaded metrics from {} (total_fetched={})", file, snapshot.totalFetched());
            return snapshot;
        } catch (IOException e) {
            log.warn("Metrics file {} is unreadable ({}); starting from zero", file, e.getMessage());
            return MetricsSnapshot.empty();
        }
    }

    private void write(MetricsSnapshot snapshot) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        mapper.writeValue(tmp.toFile(), snapshot);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
