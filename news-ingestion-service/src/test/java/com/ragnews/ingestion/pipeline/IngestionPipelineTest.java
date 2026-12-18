package com.ragnews.ingestion.pipeline;

import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.model.Sentiment;
import com.ragnews.common.opensearch.OpenSearchClientFactory;
import com.ragnews.common.opensearch.OpenSearchProperties;
import com.ragnews.ingestion.config.IngestionProperties;
import com.ragnews.ingestion.config.SourceConfig;
import com.ragnews.ingestion.fetcher.NewsFetcher;
import com.ragnews.ingestion.fetcher.RetryExecutor;
import com.ragnews.ingestion.metrics.MetricsRecorder;
import com.ragnews.ingestion.metrics.MetricsSnapshot;
import com.ragnews.ingestion.parser.ArticleParser;
import com.ragnews.ingestion.storage.NewsWriter;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks which metric each kind of failure ends up in. The news API and OpenSearch are local HTTP
 * stubs, so the real fetcher, parser and OpenSearch client run in between.
 */
class IngestionPipelineTest {

    private static final String BULK_OK = "{\"took\":1,\"errors\":false,\"items\":[]}";
    private static final String BULK_ERROR =
            "{\"error\":{\"type\":\"internal_error\",\"reason\":\"simulated\"},\"status\":500}";

    /** Decides the reply to the n-th request (starting at 1). */
    private interface Replies {
        Reply get(int requestNumber);
    }

    private record Reply(int status, String body) {
    }

    @TempDir
    Path dir;

    private HttpServer newsApi;
    private HttpServer openSearch;
    private final AtomicInteger apiCalls = new AtomicInteger();
    private final AtomicInteger bulkCalls = new AtomicInteger();

    @BeforeEach
    void startServers() throws IOException {
        newsApi = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        openSearch = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        newsApi.start();
        openSearch.start();
    }

    @AfterEach
    void stopServers() {
        newsApi.stop(0);
        openSearch.stop(0);
    }

    @Test
    void apiFailureCountsAsFailedRequestOnly() {
        serve(newsApi, apiCalls, n -> new Reply(500, "{\"message\":\"down\"}"));
        serve(openSearch, bulkCalls, n -> new Reply(200, BULK_OK));

        MetricsSnapshot metrics = ingest();

        assertThat(metrics.failedRequests()).as("one failed request, however many retries").isEqualTo(1);
        assertThat(metrics.indexFailures()).isZero();
        assertThat(metrics.totalFetched()).isZero();
        assertThat(apiCalls).hasValue(3);
        assertThat(bulkCalls).hasValue(0);
    }

    @Test
    void openSearchErrorAfterSuccessfulFetchCountsAsIndexFailuresOnly() {
        serve(newsApi, apiCalls, n -> new Reply(200, articles(2)));
        serve(openSearch, bulkCalls, n -> new Reply(500, BULK_ERROR));

        assertOnlyIndexFailures(ingest(), 2);
    }

    @Test
    void unreachableOpenSearchAfterSuccessfulFetchCountsAsIndexFailuresOnly() {
        serve(newsApi, apiCalls, n -> new Reply(200, articles(2)));
        int closedPort = openSearch.getAddress().getPort();
        openSearch.stop(0);

        assertOnlyIndexFailures(ingest(closedPort), 2);
    }

    @Test
    void failedBatchDoesNotStopTheNextOne() {
        serve(newsApi, apiCalls, n -> new Reply(200, articles(40)));   // batches of 32 and 8
        // The first batch fails on all 3 attempts, the second succeeds.
        serve(openSearch, bulkCalls, n -> n <= 3 ? new Reply(500, BULK_ERROR) : new Reply(200, BULK_OK));

        MetricsSnapshot metrics = ingest();

        assertThat(metrics.failedRequests()).isZero();
        assertThat(metrics.indexFailures()).isEqualTo(32);
        assertThat(metrics.totalIndexed()).isEqualTo(8);
        assertThat(metrics.neutralCount()).isEqualTo(40);
    }

    private static void assertOnlyIndexFailures(MetricsSnapshot metrics, int articles) {
        assertThat(metrics.failedRequests()).as("the API answered 200").isZero();
        assertThat(metrics.indexFailures()).isEqualTo(articles);
        assertThat(metrics.totalFetched()).isEqualTo(articles);
        assertThat(metrics.totalIndexed()).isZero();
    }

    private MetricsSnapshot ingest() {
        return ingest(openSearch.getAddress().getPort());
    }

    private MetricsSnapshot ingest(int openSearchPort) {
        IngestionProperties properties = new IngestionProperties(false, null, null, null, null);
        RetryExecutor retry = new RetryExecutor(
                new IngestionProperties.Retry(3, Duration.ofMillis(1), 1), millis -> { });
        OpenSearchProperties openSearchProperties = new OpenSearchProperties(
                "127.0.0.1", openSearchPort, "http", null, null, "news_test", null);
        MetricsRecorder metrics = new MetricsRecorder(dir.resolve("metrics.json"), Clock.systemUTC());

        new IngestionPipeline(new NewsFetcher(properties, retry), new ArticleParser(),
                text -> Sentiment.NEUTRAL, new FakeEmbeddings(),
                new NewsWriter(OpenSearchClientFactory.create(openSearchProperties), openSearchProperties, retry),
                metrics).run(source());
        return metrics.current();
    }

    private SourceConfig source() {
        return new SourceConfig("Stub", true, "http://127.0.0.1:" + newsApi.getAddress().getPort() + "/news",
                Map.of(), Map.of(), "0 0 8 * * *", "$.articles",
                new SourceConfig.ResponseMapping("$.title", null, "$.url", null));
    }

    private static String articles(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> "{\"title\":\"Title %d\",\"url\":\"https://example.com/%d\"}".formatted(i, i))
                .collect(Collectors.joining(",", "{\"articles\":[", "]}"));
    }

    private static void serve(HttpServer server, AtomicInteger calls, Replies replies) {
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            Reply reply = replies.get(calls.incrementAndGet());
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    private static final class FakeEmbeddings implements EmbeddingService {
        @Override
        public float[] embed(String text) {
            return new float[]{1, 0};
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            return texts.stream().map(this::embed).toList();
        }

        @Override
        public int dimension() {
            return 2;
        }
    }
}
