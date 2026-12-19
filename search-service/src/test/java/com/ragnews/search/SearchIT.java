package com.ragnews.search;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.model.Sentiment;
import com.ragnews.common.opensearch.NewsIndexManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Refresh;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls the search API over HTTP, with a real OpenSearch and the real embedding model behind it. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"search.max-size=5", "search.max-results=5"})
class SearchIT {

    /** Same version as in docker-compose.yml. */
    @Container
    static final GenericContainer<?> OPENSEARCH = new GenericContainer<>("opensearchproject/opensearch:3.10.1")
            .withEnv("discovery.type", "single-node")
            .withEnv("DISABLE_SECURITY_PLUGIN", "true")
            .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
            .withEnv("OPENSEARCH_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health").forPort(9200).withStartupTimeout(Duration.ofMinutes(3)));

    private static final List<String> TITLES = List.of(
            "Shares plunge as Wall Street suffers its worst day in years",
            "Striker scores twice as home side wins the cup final",
            "Glaciers are melting faster than expected, scientists warn",
            "New vaccine protects children against malaria",
            "Local bakery wins award for best sourdough bread",
            "Parliament votes on new election law",
            "Spacecraft lands on the far side of the Moon");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("opensearch.host", OPENSEARCH::getHost);
        registry.add("opensearch.port", () -> OPENSEARCH.getMappedPort(9200));
    }

    @Autowired
    OpenSearchClient client;
    @Autowired
    NewsIndexManager indexManager;
    @Autowired
    EmbeddingService embeddings;
    @Value("${local.server.port}")
    int port;

    @BeforeEach
    void indexArticles() throws IOException {
        for (int i = 0; i < TITLES.size(); i++) {
            String id = "article-" + i;
            NewsDocument article = new NewsDocument(TITLES.get(i), "", "https://example.com/" + i, "Test",
                    Instant.parse("2025-01-15T08:00:00Z"), Sentiment.NEUTRAL, embeddings.embed(TITLES.get(i)));
            client.index(r -> r.index(indexManager.index()).id(id).document(article).refresh(Refresh.True));
        }
    }

    @Test
    void findsArticlesByMeaningWithoutSharedWords() throws Exception {
        assertThat(topResult("stock market crash")).isEqualTo(TITLES.get(0));
        assertThat(topResult("football match result")).isEqualTo(TITLES.get(1));
        assertThat(topResult("climate change")).isEqualTo(TITLES.get(2));
    }

    @Test
    void returnsArticleFieldsWithoutTheVector() throws Exception {
        Map<String, Object> result = search("stock market crash", 1, 1).read("$.results[0]");

        assertThat(result).containsOnlyKeys(
                "id", "title", "content", "url", "source", "timestamp", "sentiment", "score");
        assertThat(result).containsEntry("id", "article-0").containsEntry("source", "Test")
                .containsEntry("sentiment", "neutral").containsEntry("timestamp", "2025-01-15T08:00:00Z");
        assertThat((Double) result.get("score")).isBetween(0.5, 1.0);
    }

    /** 7 articles are indexed, but only the nearest 5 (search.max-results) can be paged through. */
    @Test
    void pagesThroughTheNearestArticlesWithoutRepeats() throws Exception {
        List<String> ids = new ArrayList<>();
        List<Double> scores = new ArrayList<>();
        for (int page = 1; page <= 3; page++) {
            DocumentContext response = search("science news", page, 2);
            assertThat(response.<Integer>read("$.total")).isEqualTo(5);
            assertThat(response.<Integer>read("$.totalPages")).isEqualTo(3);
            assertThat(response.<Boolean>read("$.hasNext")).isEqualTo(page < 3);
            ids.addAll(response.read("$.results[*].id"));
            scores.addAll(response.read("$.results[*].score"));
        }

        assertThat(ids).hasSize(5).doesNotHaveDuplicates();
        assertThat(scores).isSortedAccordingTo(Comparator.reverseOrder());
    }

    private String topResult(String query) throws Exception {
        return search(query, 1, 1).read("$.results[0].title");
    }

    private DocumentContext search(String query, int page, int size) throws Exception {
        URI uri = URI.create("http://127.0.0.1:%d/search?q=%s&page=%d&size=%d".formatted(
                port, URLEncoder.encode(query, StandardCharsets.UTF_8), page, size));
        try (HttpClient http = HttpClient.newHttpClient()) {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            return JsonPath.parse(response.body());
        }
    }
}
