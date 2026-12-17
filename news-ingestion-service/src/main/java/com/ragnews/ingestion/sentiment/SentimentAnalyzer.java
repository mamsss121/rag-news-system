package com.ragnews.ingestion.sentiment;

import com.ragnews.common.model.Sentiment;

/** Classifies the tone of a text. Provide another bean of this type to swap the implementation. */
public interface SentimentAnalyzer {

    Sentiment analyze(String text);
}
