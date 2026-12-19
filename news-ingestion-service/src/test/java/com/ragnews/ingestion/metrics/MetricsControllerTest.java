package com.ragnews.ingestion.metrics;

import com.ragnews.common.model.Sentiment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MetricsControllerTest {

    @TempDir
    Path dir;

    @Test
    void servesTheSameJsonAsTheMetricsFile() throws Exception {
        Path file = dir.resolve("metrics.json");
        MetricsRecorder recorder = new MetricsRecorder(file, Clock.systemUTC());
        RunStats run = new RunStats("NewsAPI");
        run.addFetched(1);
        run.addSentiment(Sentiment.POSITIVE);
        run.addIndexed(1, 0);
        recorder.record(run);

        mvc(recorder).perform(get("/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources.NewsAPI.positive_count").value(1))
                .andExpect(content().string(Files.readString(file)));
    }

    @Test
    void servesZerosBeforeTheFirstRun() throws Exception {
        mvc(new MetricsRecorder(dir.resolve("none.json"), Clock.systemUTC())).perform(get("/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_fetched").value(0))
                .andExpect(jsonPath("$.last_updated").isEmpty())
                .andExpect(jsonPath("$.sources").isEmpty());
    }

    private static MockMvc mvc(MetricsRecorder recorder) {
        return MockMvcBuilders.standaloneSetup(new MetricsController(recorder)).build();
    }
}
