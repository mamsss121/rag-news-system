package com.ragnews.search.service;

import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.opensearch.OpenSearchProperties;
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

    public NewsSearchService(EmbeddingService embeddingService, OpenSearchClient client,
                             OpenSearchProperties properties) {
        this.embeddingService = embeddingService;
        this.client = client;
        this.index = properties.index();
    }

    /** Returns the {@code size} articles closest in meaning to {@code query}, best first. */
    public List<SearchResult> search(String query, int size) {
        List<Float> vector = toList(embeddingService.embed(query));

        SearchResponse<NewsDocument> response;
        try {
            response = client.search(s -> s
                            .index(index)
                            .size(size)
                            .source(src -> src.filter(f -> f.excludes(EMBEDDING_FIELD)))
                            .query(q -> q.knn(knn -> knn
                                    .field(EMBEDDING_FIELD)
                                    .vector(vector)
                                    .k(size))),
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
        log.info("Search q=\"{}\" size={} -> {} result(s) in {} ms", query, size, results.size(), response.took());
        return results;
    }

    private static List<Float> toList(float[] vector) {
        List<Float> list = new ArrayList<>(vector.length);
        for (float v : vector) list.add(v);
        return list;
    }
}
