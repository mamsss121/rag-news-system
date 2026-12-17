package com.ragnews.common;

import com.ragnews.common.embedding.MiniLmEmbeddingService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MiniLmEmbeddingServiceTest {

    private static MiniLmEmbeddingService service;

    @BeforeAll
    static void loadModel() {
        service = new MiniLmEmbeddingService();
    }

    @Test
    void producesVectorsOfDeclaredDimension() {
        assertThat(service.dimension()).isEqualTo(384);
        assertThat(service.embed("Stock market hits record high")).hasSize(384);
        assertThat(service.embedAll(List.of("a", "b"))).hasSize(2);
    }

    @Test
    void semanticallyCloseTextsScoreHigherThanUnrelatedOnes() {
        float[] query = service.embed("stock market crash");
        float[] related = service.embed("Shares plunge as Wall Street suffers its worst day in years");
        float[] unrelated = service.embed("Local bakery wins award for best sourdough bread");

        assertThat(cosine(query, related)).isGreaterThan(cosine(query, unrelated));
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
