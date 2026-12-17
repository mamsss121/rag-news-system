package com.ragnews.ingestion.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SourcesLoaderTest {

    @Test
    void loadsValidSources() {
        MockEnvironment env = validSource(new MockEnvironment(), 0, "NewsAPI")
                .withProperty("sources[0].params.apiKey", "secret")
                .withProperty("sources[0].articles-path", "$.articles");   // relaxed name is fine

        assertThat(new SourcesLoader(env).sources())
                .singleElement()
                .satisfies(s -> {
                    assertThat(s.name()).isEqualTo("NewsAPI");
                    assertThat(s.params()).containsEntry("apiKey", "secret");
                    assertThat(s.articlesPath()).isEqualTo("$.articles");
                });
    }

    @Test
    void skipsSourceWithMisspelledKeyButKeepsTheOthers() {
        MockEnvironment env = validSource(new MockEnvironment(), 0, "NewsAPI");
        validSource(env, 1, "TheGuardian").withProperty("sources[1].enable", "false");

        assertThat(SourcesLoader.unknownKeys(env)).isEqualTo(Map.of(1, Set.of("enable")));
        assertThat(new SourcesLoader(env).sources()).extracting(SourceConfig::name).containsExactly("NewsAPI");
    }

    @Test
    void detectsUnknownKeysInsideResponseMapping() {
        MockEnvironment env = validSource(new MockEnvironment(), 0, "NewsAPI")
                .withProperty("sources[0].responseMapping.titel", "$.title");

        assertThat(SourcesLoader.unknownKeys(env)).isEqualTo(Map.of(0, Set.of("responseMapping.titel")));
        assertThat(new SourcesLoader(env).sources()).isEmpty();
    }

    @Test
    void disabledSourceIsNotLoaded() {
        MockEnvironment env = validSource(new MockEnvironment(), 0, "NewsAPI")
                .withProperty("sources[0].enabled", "false");

        assertThat(new SourcesLoader(env).sources()).isEmpty();
    }

    private static MockEnvironment validSource(MockEnvironment env, int i, String name) {
        String p = "sources[" + i + "].";
        return env.withProperty(p + "name", name)
                .withProperty(p + "url", "https://example.com/" + name)
                .withProperty(p + "schedule", "0 0 8 * * *")
                .withProperty(p + "responseMapping.title", "$.title");
    }
}
