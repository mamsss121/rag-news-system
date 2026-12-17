package com.ragnews.search.api;

import com.ragnews.search.service.SearchResult;

import java.util.List;

/**
 * Body of {@code GET /search}.
 *
 * @param query   the query as received
 * @param count   number of results returned
 * @param results matching articles, most similar first
 */
public record SearchResponse(String query, int count, List<SearchResult> results) {
}
