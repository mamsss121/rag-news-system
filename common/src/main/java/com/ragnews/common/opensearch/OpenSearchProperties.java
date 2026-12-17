package com.ragnews.common.opensearch;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Connection settings for OpenSearch, bound from {@code opensearch.*}.
 *
 * @param host     host name
 * @param port     HTTP port
 * @param scheme   http or https
 * @param username optional basic-auth user
 * @param password optional basic-auth password
 * @param index    name of the news index
 * @param startupTimeout how long to wait for OpenSearch to become reachable at startup
 */
@ConfigurationProperties(prefix = "opensearch")
public record OpenSearchProperties(
        String host,
        Integer port,
        String scheme,
        String username,
        String password,
        String index,
        Duration startupTimeout) {

    public OpenSearchProperties {
        host = host == null || host.isBlank() ? "localhost" : host;
        port = port == null ? 9200 : port;
        scheme = scheme == null || scheme.isBlank() ? "http" : scheme;
        index = index == null || index.isBlank() ? "news_articles" : index;
        startupTimeout = startupTimeout == null ? Duration.ofSeconds(90) : startupTimeout;
    }

    public boolean hasCredentials() {
        return username != null && !username.isBlank();
    }
}
