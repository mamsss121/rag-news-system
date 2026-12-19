package com.ragnews.ingestion.metrics;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only metrics for the dashboard page ({@code static/index.html}). */
@RestController
public class MetricsController {

    private final MetricsRecorder metrics;

    public MetricsController(MetricsRecorder metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/metrics")
    public ResponseEntity<String> metrics() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .body(metrics.currentAsJson());
    }
}
