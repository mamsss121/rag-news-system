package com.ragnews.ingestion;

import com.ragnews.ingestion.config.SourceConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Source definitions mirroring config/sources.yaml, for tests. */
public final class TestSources {

    private TestSources() {
    }

    public static SourceConfig newsApi() {
        return new SourceConfig("NewsAPI", true, "https://newsapi.org/v2/top-headlines",
                Map.of("country", "us"), Map.of(), "0 0 8 * * *", "$.articles",
                new SourceConfig.ResponseMapping("$.title", "$.description", "$.url", "$.publishedAt"));
    }

    public static SourceConfig guardian() {
        return new SourceConfig("TheGuardian", true, "https://content.guardianapis.com/search",
                Map.of("api-key", "test"), Map.of(), "0 15 8 * * *", "$.response.results",
                new SourceConfig.ResponseMapping("$.webTitle", "$.fields.trailText", "$.webUrl",
                        "$.webPublicationDate"));
    }

    public static String resource(String name) {
        try (InputStream in = TestSources.class.getResourceAsStream("/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
