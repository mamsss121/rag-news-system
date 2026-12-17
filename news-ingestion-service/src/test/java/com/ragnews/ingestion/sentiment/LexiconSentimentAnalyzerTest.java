package com.ragnews.ingestion.sentiment;

import org.junit.jupiter.api.Test;

import static com.ragnews.common.model.Sentiment.NEGATIVE;
import static com.ragnews.common.model.Sentiment.NEUTRAL;
import static com.ragnews.common.model.Sentiment.POSITIVE;
import static org.assertj.core.api.Assertions.assertThat;

class LexiconSentimentAnalyzerTest {

    private final LexiconSentimentAnalyzer analyzer =
            new LexiconSentimentAnalyzer(LexiconSentimentAnalyzer.loadLexicon("/sentiment/lexicon.tsv"), 2);

    @Test
    void classifiesClearCases() {
        assertThat(analyzer.analyze("Stock market hits record high as profits surge")).isEqualTo(POSITIVE);
        assertThat(analyzer.analyze("Earthquake kills dozens and destroys homes")).isEqualTo(NEGATIVE);
        assertThat(analyzer.analyze("City council publishes its quarterly schedule")).isEqualTo(NEUTRAL);
    }

    @Test
    void negationFlipsTheNextSentimentWord() {
        assertThat(analyzer.score("the deal was successful")).isPositive();
        assertThat(analyzer.score("the deal was not successful")).isNegative();
        assertThat(analyzer.score("talks didn't fail")).isPositive();
    }

    @Test
    void emptyTextIsNeutral() {
        assertThat(analyzer.analyze("")).isEqualTo(NEUTRAL);
        assertThat(analyzer.analyze(null)).isEqualTo(NEUTRAL);
    }
}
