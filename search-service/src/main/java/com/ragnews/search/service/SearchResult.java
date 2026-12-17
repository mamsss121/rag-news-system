package com.ragnews.search.service;

import com.ragnews.common.model.Sentiment;

import java.time.Instant;

/**
 * One matching article.
 *
 * @param score similarity to the query, from 0 to 1 (1 = same meaning)
 */
public record SearchResult(
        String id,
        String title,
        String content,
        String url,
        String source,
        Instant timestamp,
        Sentiment sentiment,
        double score) {
}
