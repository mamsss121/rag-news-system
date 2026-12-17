package com.ragnews.ingestion.config;

import java.util.Map;

/**
 * One external news API, as declared in {@code config/sources.yaml}.
 *
 * @param name            unique source name, stored on every article
 * @param enabled         false switches the source off; defaults to true
 * @param url             endpoint called with HTTP GET
 * @param params          query parameters
 * @param headers         extra HTTP headers
 * @param schedule        Spring cron expression for the daily run
 * @param articlesPath    JSONPath to the array of articles in the response
 * @param responseMapping JSONPath of each article field, relative to one article
 */
public record SourceConfig(
        String name,
        Boolean enabled,
        String url,
        Map<String, String> params,
        Map<String, String> headers,
        String schedule,
        String articlesPath,
        ResponseMapping responseMapping) {

    public SourceConfig {
        enabled = enabled == null || enabled;
        params = params == null ? Map.of() : Map.copyOf(params);
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        articlesPath = articlesPath == null || articlesPath.isBlank() ? "$" : articlesPath;
    }

    /**
     * @param title     JSONPath of the title (required)
     * @param content   JSONPath of the body or description
     * @param url       JSONPath of the article link
     * @param timestamp JSONPath of the publication date (ISO-8601)
     */
    public record ResponseMapping(String title, String content, String url, String timestamp) {
    }
}
