package com.ragnews.common.embedding;

import java.util.List;

/** Turns text into a dense vector. Ingestion and search must use the same implementation. */
public interface EmbeddingService {

    float[] embed(String text);

    List<float[]> embedAll(List<String> texts);

    /** Vector length produced by this model; used for the index mapping. */
    int dimension();
}
