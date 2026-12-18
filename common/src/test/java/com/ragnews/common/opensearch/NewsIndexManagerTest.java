package com.ragnews.common.opensearch;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Index creation against an OpenSearch stub that says the index is missing and then rejects the
 * create request, as happens when the other service creates the index in between.
 */
class NewsIndexManagerTest {

    private static final String INDEX = "news_test";
    private static final String INDEX_HEALTH = "GET /_cluster/health/" + INDEX;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String createErrorType;
    private boolean indexBecomesReady = true;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void acceptsIndexCreatedConcurrentlyOnceItIsReady() {
        createErrorType = "resource_already_exists_exception";

        assertThatCode(() -> manager().ensureIndex()).doesNotThrowAnyException();

        assertThat(requests).endsWith("PUT /" + INDEX, INDEX_HEALTH);
    }

    @Test
    void failsWhenConcurrentlyCreatedIndexDoesNotBecomeReady() {
        createErrorType = "resource_already_exists_exception";
        indexBecomesReady = false;

        assertThatThrownBy(() -> manager().ensureIndex()).hasMessageContaining("not ready");
    }

    @Test
    void surfacesOtherCreationErrors() {
        createErrorType = "mapper_parsing_exception";

        assertThatThrownBy(() -> manager().ensureIndex())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 400")
                .hasMessageContaining("mapper_parsing_exception");
        assertThat(requests).doesNotContain(INDEX_HEALTH);
    }

    private NewsIndexManager manager() {
        OpenSearchProperties properties = new OpenSearchProperties("127.0.0.1", server.getAddress().getPort(),
                "http", null, null, INDEX, Duration.ofSeconds(2));
        return new NewsIndexManager(OpenSearchClientFactory.create(properties), INDEX, 384,
                properties.startupTimeout());
    }

    private void handle(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        String request = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
        requests.add(request);
        if (request.startsWith("HEAD ")) {
            exchange.sendResponseHeaders(404, -1);
        } else if (request.startsWith("PUT ")) {
            reply(exchange, 400, """
                    {"error":{"root_cause":[],"type":"%s","reason":"simulated"},"status":400}"""
                    .formatted(createErrorType));
        } else if (request.equals(INDEX_HEALTH) && !indexBecomesReady) {
            reply(exchange, 408, health("red", true));
        } else {
            reply(exchange, 200, health("green", false));
        }
        exchange.close();
    }

    private static void reply(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    private static String health(String status, boolean timedOut) {
        return """
                {"cluster_name":"stub","status":"%s","timed_out":%s,"number_of_nodes":1,
                 "number_of_data_nodes":1,"active_primary_shards":1,"active_shards":1,"relocating_shards":0,
                 "initializing_shards":0,"unassigned_shards":0,"delayed_unassigned_shards":0,
                 "number_of_pending_tasks":0,"number_of_in_flight_fetch":0,
                 "task_max_waiting_in_queue_millis":0,"active_shards_percent_as_number":100.0}"""
                .formatted(status, timedOut);
    }
}
