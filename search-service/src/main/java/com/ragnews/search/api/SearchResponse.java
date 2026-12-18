package com.ragnews.search.api;

import com.ragnews.search.service.SearchPage;
import com.ragnews.search.service.SearchResult;

import java.util.List;

/**
 * Body of {@code GET /search}.
 *
 * @param query      the query as received, trimmed
 * @param page       page number, starting at 1
 * @param size       requested page size
 * @param count      number of results on this page
 * @param total      results available across all pages
 * @param totalPages number of pages at this page size
 * @param hasNext    whether another page follows
 * @param results    matching articles, most similar first
 */
public record SearchResponse(
        String query,
        int page,
        int size,
        int count,
        long total,
        long totalPages,
        boolean hasNext,
        List<SearchResult> results) {

    static SearchResponse of(String query, int page, int size, SearchPage found) {
        long totalPages = (found.total() + size - 1) / size;
        return new SearchResponse(query, page, size, found.results().size(), found.total(),
                totalPages, page < totalPages, found.results());
    }
}
