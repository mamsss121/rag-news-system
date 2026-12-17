package com.ragnews.ingestion.parser;

import java.time.Instant;

/**
 * A parsed and normalized article, before sentiment and embedding.
 *
 * @param id        stable id derived from the URL (or source + title), so re-fetching overwrites
 * @param title     clean title
 * @param content   clean body text, may be empty
 * @param url       link to the original article, may be null
 * @param source    configured source name
 * @param timestamp publication time
 */
public record NewsArticle(String id, String title, String content, String url, String source, Instant timestamp) {
}
