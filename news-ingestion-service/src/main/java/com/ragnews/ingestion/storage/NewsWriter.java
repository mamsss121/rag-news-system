package com.ragnews.ingestion.storage;

import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.opensearch.OpenSearchProperties;
import com.ragnews.ingestion.fetcher.RetryExecutor;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.BulkOperation;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/** Bulk-indexes news documents. Documents are keyed by article id, so re-indexing overwrites. */
@Component
public class NewsWriter {

    private static final Logger log = LoggerFactory.getLogger(NewsWriter.class);

    private final OpenSearchClient client;
    private final String index;
    private final RetryExecutor retry;

    /** Outcome of one bulk request. */
    public record WriteResult(int indexed, int failed) {
    }

    public NewsWriter(OpenSearchClient client, OpenSearchProperties properties, RetryExecutor retry) {
        this.client = client;
        this.index = properties.index();
        this.retry = retry;
    }

    /** @param documents article id → document */
    public WriteResult write(Map<String, NewsDocument> documents) {
        if (documents.isEmpty()) return new WriteResult(0, 0);

        List<BulkOperation> operations = documents.entrySet().stream()
                .map(e -> BulkOperation.of(op -> op.index(i -> i.id(e.getKey()).document(e.getValue()))))
                .toList();

        BulkResponse response = retry.execute("Bulk index of " + operations.size() + " documents",
                () -> send(operations),
                e -> e instanceof UncheckedIOException);

        int failed = 0;
        if (response.errors()) {
            for (BulkResponseItem item : response.items()) {
                if (item.error() != null) {
                    failed++;
                    log.warn("Could not index document {}: {}", item.id(), item.error().reason());
                }
            }
        }
        return new WriteResult(operations.size() - failed, failed);
    }

    private BulkResponse send(List<BulkOperation> operations) {
        try {
            return client.bulk(b -> b.index(index).operations(operations));
        } catch (IOException e) {
            throw new UncheckedIOException("Bulk request to OpenSearch failed: " + e.getMessage(), e);
        }
    }
}
