package com.ragnews.common.embedding;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Local embedding model (sentence-transformers/all-MiniLM-L6-v2, 384 dimensions) running
 * in-process via ONNX Runtime. No network calls or API keys are needed.
 */
public class MiniLmEmbeddingService implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(MiniLmEmbeddingService.class);

    private final EmbeddingModel model;

    public MiniLmEmbeddingService() {
        long start = System.currentTimeMillis();
        this.model = new AllMiniLmL6V2EmbeddingModel();
        log.info("Loaded all-MiniLM-L6-v2 embedding model in {} ms", System.currentTimeMillis() - start);
    }

    @Override
    public float[] embed(String text) {
        return model.embed(text).content().vector();
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        List<TextSegment> segments = texts.stream().map(TextSegment::from).toList();
        return model.embedAll(segments).content().stream().map(Embedding::vector).toList();
    }

    @Override
    public int dimension() {
        return model.dimension();
    }
}
