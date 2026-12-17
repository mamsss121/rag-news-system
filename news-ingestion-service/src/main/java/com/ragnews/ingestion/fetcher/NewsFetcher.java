package com.ragnews.ingestion.fetcher;

import com.ragnews.ingestion.config.IngestionProperties;
import com.ragnews.ingestion.config.SourceConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;

/**
 * Generic HTTP client for any configured news API. Everything source specific (URL, params,
 * headers) comes from {@link SourceConfig}, so new sources need no code.
 */
@Component
public class NewsFetcher {

    private static final Logger log = LoggerFactory.getLogger(NewsFetcher.class);
    private static final int MAX_ERROR_BODY = 300;

    private final RestClient restClient;
    private final RetryExecutor retry;

    public NewsFetcher(IngestionProperties properties, RetryExecutor retry) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.http().connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.http().readTimeout());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("User-Agent", "rag-news-ingestion/1.0")
                .build();
        this.retry = retry;
    }

    /** Fetches the raw response body of a source, retrying temporary failures. */
    public String fetch(SourceConfig source) {
        URI uri = buildUri(source);
        log.info("Fetching news from '{}' ({})", source.name(), source.url());
        return retry.execute("Fetch from '" + source.name() + "'",
                () -> call(source, uri),
                e -> e instanceof FetchException fe && fe.retryable());
    }

    static URI buildUri(SourceConfig source) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(source.url());
        source.params().forEach((key, value) -> {
            if (value != null && !value.isBlank()) builder.queryParam(key, value);
        });
        return builder.encode().build().toUri();
    }

    private String call(SourceConfig source, URI uri) {
        try {
            String body = restClient.get()
                    .uri(uri)
                    .headers(h -> source.headers().forEach(h::set))
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                throw new FetchException("Empty response from '" + source.name() + "'", true, null);
            }
            return body;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            boolean retryable = status == 429 || e.getStatusCode().is5xxServerError();
            throw new FetchException("HTTP " + status + " from '" + source.name() + "': "
                    + abbreviate(e.getResponseBodyAsString()), retryable, e);
        } catch (ResourceAccessException e) {
            throw new FetchException("I/O error calling '" + source.name() + "': " + e.getMessage(), true, e);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) return "";
        String oneLine = text.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= MAX_ERROR_BODY ? oneLine : oneLine.substring(0, MAX_ERROR_BODY) + "...";
    }
}
