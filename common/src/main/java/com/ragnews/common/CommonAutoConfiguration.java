package com.ragnews.common;

import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.embedding.MiniLmEmbeddingService;
import com.ragnews.common.opensearch.NewsIndexManager;
import com.ragnews.common.opensearch.OpenSearchClientFactory;
import com.ragnews.common.opensearch.OpenSearchProperties;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Beans shared by the ingestion and search services. Each can be overridden by declaring its own bean. */
@AutoConfiguration
@EnableConfigurationProperties(OpenSearchProperties.class)
public class CommonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EmbeddingService embeddingService() {
        return new MiniLmEmbeddingService();
    }

    @Bean
    @ConditionalOnMissingBean
    public OpenSearchClient openSearchClient(OpenSearchProperties props) {
        return OpenSearchClientFactory.create(props);
    }

    @Bean
    @ConditionalOnMissingBean
    public NewsIndexManager newsIndexManager(OpenSearchClient client, OpenSearchProperties props,
                                             EmbeddingService embeddingService) {
        return new NewsIndexManager(client, props.index(), embeddingService.dimension(), props.startupTimeout());
    }

    /** Creates the news index on startup if it is missing (idempotent, safe for both services). */
    @Bean
    public ApplicationRunner newsIndexInitializer(NewsIndexManager indexManager) {
        return args -> indexManager.ensureIndex();
    }
}
