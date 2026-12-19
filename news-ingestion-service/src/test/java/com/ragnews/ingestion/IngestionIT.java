package com.ragnews.ingestion;

import com.jayway.jsonpath.JsonPath;
import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.model.Sentiment;
import com.ragnews.common.opensearch.NewsIndexManager;
import com.ragnews.ingestion.config.SourcesLoader;
import com.ragnews.ingestion.metrics.MetricsRecorder;
import com.ragnews.ingestion.metrics.MetricsSnapshot;
import com.ragnews.ingestion.pipeline.IngestionPipeline;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opensearch.client.opensearch.OpenSearchClient;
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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the whole ingestion service against a real OpenSearch. Only the news APIs are replaced, by a
 * local HTTP stub returning sample responses.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "SOURCES_CONFIG=src/test/resources/it-sources.yaml",
        "ingestion.run-on-startup=false",
        "ingestion.retry.initial-backoff=10ms"})
class IngestionIT {

    /** Same version as in docker-compose.yml. */
    @Container
    static final GenericContainer<?> OPENSEARCH = new GenericContainer<>("opensearchproject/opensearch:3.10.1")
            .withEnv("discovery.type", "single-node")
            .withEnv("DISABLE_SECURITY_PLUGIN", "true")
            .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
            .withEnv("OPENSEARCH_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health").forPort(9200).withStartupTimeout(Duration.ofMinutes(3)));

    private static final HttpServer NEWS_APIS = startNewsApis();
    private static volatile int newsApiStatus = 200;

    @TempDir
    static Path dir;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("opensearch.host", OPENSEARCH::getHost);
        registry.add("opensearch.port", () -> OPENSEARCH.getMappedPort(9200));
        registry.add("stub.url", () -> "http://127.0.0.1:" + NEWS_APIS.getAddress().getPort());
        registry.add("ingestion.metrics.file", () -> dir.resolve("metrics.json").toString());
    }

    @Autowired
    OpenSearchClient client;
    @Autowired
    NewsIndexManager indexManager;
    @Autowired
    SourcesLoader sources;
    @Autowired
    IngestionPipeline pipeline;
    @Autowired
    MetricsRecorder metrics;
    @Value("${local.server.port}")
    int port;

    private MetricsSnapshot before;

    @BeforeEach
    void startWithEmptyIndex() throws IOException {
        newsApiStatus = 200;
        client.indices().delete(d -> d.index(indexManager.index()));
        indexManager.ensureIndex();
        before = metrics.current();
    }

    @AfterAll
    static void stopNewsApis() {
        NEWS_APIS.stop(0);
    }

    @Test
    void storesCompleteArticlesFromEverySource() throws IOException {
        ingestAll();

        Map<String, NewsDocument> byTitle = storedArticles().stream()
                .collect(Collectors.toMap(NewsDocument::title, d -> d));
        assertThat(byTitle).containsOnlyKeys("Stocks surge as inflation cools",
                "Floods devastate coastal towns", "Article with no fields block");

        NewsDocument stocks = byTitle.get("Stocks surge as inflation cools");
        assertThat(stocks.source()).isEqualTo("NewsAPI");
        assertThat(stocks.content()).isEqualTo("Wall Street rallied & the S&P 500 hit a record high.");
        assertThat(stocks.url()).isEqualTo("https://example.com/stocks");
        assertThat(stocks.timestamp()).isEqualTo(Instant.parse("2025-01-15T08:00:00Z"));
        assertThat(stocks.sentiment()).isEqualTo(Sentiment.POSITIVE);
        assertThat(stocks.embedding()).hasSize(384);
        assertThat(byTitle.get("Floods devastate coastal towns").source()).isEqualTo("TheGuardian");
    }

    @Test
    void ingestingAgainUpdatesArticlesInsteadOfDuplicatingThem() throws IOException {
        ingestAll();
        ingestAll();

        assertThat(storedArticles()).hasSize(3);
        assertThat(metrics.current().totalIndexed() - before.totalIndexed()).isEqualTo(6);
    }

    @Test
    void failedApiCountsAsFailedRequestsOnly() throws IOException {
        newsApiStatus = 500;

        ingestAll();

        assertThat(storedArticles()).isEmpty();
        assertThat(metrics.current().failedRequests() - before.failedRequests()).isEqualTo(2);
        assertThat(metrics.current().indexFailures()).isEqualTo(before.indexFailures());
    }

    @Test
    void articlesRejectedByOpenSearchCountAsIndexFailuresOnly() throws IOException {
        client.indices().putSettings(s -> s.index(indexManager.index()).settings(i -> i.blocksWrite(true)));

        ingestAll();

        assertThat(metrics.current().indexFailures() - before.indexFailures()).isEqualTo(3);
        assertThat(metrics.current().failedRequests()).isEqualTo(before.failedRequests());
    }

    @Test
    void servicesCanCreateTheIndexAtTheSameTime() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                client.indices().delete(d -> d.index(indexManager.index()));
                CyclicBarrier start = new CyclicBarrier(2);
                List<Future<?>> services = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    services.add(pool.submit(() -> {
                        start.await();
                        indexManager.ensureIndex();
                        return null;
                    }));
                }
                for (Future<?> service : services) service.get(60, TimeUnit.SECONDS);   // fails if either one failed
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void servesDashboardAndMetrics() throws Exception {
        ingestAll();

        assertThat(get("/").body()).contains("News ingestion metrics");
        HttpResponse<String> response = get("/metrics");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(Files.readString(dir.resolve("metrics.json")));
        assertThat(JsonPath.<Integer>read(response.body(), "$.sources.NewsAPI.total_fetched")).isPositive();
    }

    private void ingestAll() {
        assertThat(sources.sources()).hasSize(2);
        sources.sources().forEach(pipeline::run);
    }

    private List<NewsDocument> storedArticles() throws IOException {
        client.indices().refresh(r -> r.index(indexManager.index()));
        return client.search(s -> s.index(indexManager.index()).size(100), NewsDocument.class)
                .hits().hits().stream().map(h -> h.source()).toList();
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    private static HttpServer startNewsApis() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                String file = exchange.getRequestURI().getPath().substring(1) + "-response.json";
                byte[] body = TestSources.resource(file).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(newsApiStatus, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the news API stub", e);
        }
    }
}
