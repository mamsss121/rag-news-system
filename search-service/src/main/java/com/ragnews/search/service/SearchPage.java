package com.ragnews.search.service;

import java.util.List;

/**
 * One page of search results.
 *
 * @param total   results available across all pages (at most {@code search.max-results})
 * @param results articles on this page, most similar first
 */
public record SearchPage(long total, List<SearchResult> results) {
}
