package com.ragnews.search.service;

import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.opensearch.OpenSearchProperties;
import com.ragnews.search.config.SearchProperties;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.core.SearchResponse;
import org.opensearch.client.opensearch.core.search.Hit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Semantic search: embeds the query with the same model used at ingestion, then asks
 * OpenSearch for the k nearest article vectors (cosine similarity).
 */
@Service
public class NewsSearchService {

    private static final Logger log = LoggerFactory.getLogger(NewsSearchService.class);
    private static final String EMBEDDING_FIELD = "embedding";

    private final EmbeddingService embeddingService;
    private final OpenSearchClient client;
    private final String index;
    private final int maxResults;

    public NewsSearchService(EmbeddingService embeddingService, OpenSearchClient client,
                             OpenSearchProperties properties, SearchProperties searchProperties) {
        this.embeddingService = embeddingService;
        this.client = client;
        this.index = properties.index();
        this.maxResults = searchProperties.maxResults();
    }

    /**
     * Returns one page of the articles closest in meaning to {@code query}, best first.
     *
     * <p>Every page is cut from the same list of the {@code search.max-results} nearest articles.
     * k-NN search is approximate and its ranking can shift with k, so using a different k per page
     * could repeat or skip articles between pages.
     *
     * @param page page number, starting at 1
     */
    public SearchPage search(String query, int page, int size) {
        int from = (page - 1) * size;
        int limit = Math.min(size, maxResults - from);
        List<Float> vector = toList(embeddingService.embed(query));

        SearchResponse<NewsDocument> response;
        try {
            response = client.search(s -> s
                            .index(index)
                            .from(from)
                            .size(limit)
                            .source(src -> src.filter(f -> f.excludes(EMBEDDING_FIELD)))
                            .query(q -> q.knn(knn -> knn
                                    .field(EMBEDDING_FIELD)
                                    .vector(vector)
                                    .k(maxResults))),
                    NewsDocument.class);
        } catch (IOException | RuntimeException e) {
            log.error("k-NN search in index '{}' failed: {}", index, e.getMessage());
            throw new SearchUnavailableException("Search backend unavailable", e);
        }

        List<SearchResult> results = new ArrayList<>();
        for (Hit<NewsDocument> hit : response.hits().hits()) {
            NewsDocument doc = hit.source();
            if (doc == null) continue;
            double score = hit.score() == null ? 0 : Math.round(hit.score() * 10_000) / 10_000.0;
            results.add(new SearchResult(hit.id(), doc.title(), doc.content(), doc.url(), doc.source(),
                    doc.timestamp(), doc.sentiment(), score));
        }
        long matched = response.hits().total() == null ? results.size() : response.hits().total().value();
        long total = Math.min(matched, maxResults);
        log.info("Search q=\"{}\" page={} size={} -> {} of {} result(s) in {} ms",
                query, page, size, results.size(), total, response.took());
        return new SearchPage(total, results);
    }

    private static List<Float> toList(float[] vector) {
        List<Float> list = new ArrayList<>(vector.length);
        for (float v : vector) list.add(v);
        return list;
    }
}
