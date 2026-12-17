package com.ragnews.search.api;

import com.ragnews.search.config.SearchProperties;
import com.ragnews.search.service.NewsSearchService;
import com.ragnews.search.service.SearchResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Semantic news search.
 *
 * <pre>GET /search?q=stock market crash&amp;size=5</pre>
 */
@RestController
public class SearchController {

    private final NewsSearchService searchService;
    private final SearchProperties properties;

    public SearchController(NewsSearchService searchService, SearchProperties properties) {
        this.searchService = searchService;
        this.properties = properties;
    }

    /**
     * @param q    free-text query (required)
     * @param size number of results, 1 to {@code search.max-size}; defaults to {@code search.default-size}
     */
    @GetMapping("/search")
    public SearchResponse search(@RequestParam("q") String q,
                                 @RequestParam(value = "size", required = false) Integer size) {
        String query = q.strip();
        if (query.isEmpty()) {
            throw new InvalidSearchRequestException("Parameter 'q' must not be blank");
        }
        if (query.length() > properties.maxQueryLength()) {
            throw new InvalidSearchRequestException(
                    "Parameter 'q' must be at most " + properties.maxQueryLength() + " characters");
        }
        int k = size == null ? properties.defaultSize() : size;
        if (k < 1 || k > properties.maxSize()) {
            throw new InvalidSearchRequestException(
                    "Parameter 'size' must be between 1 and " + properties.maxSize());
        }
        List<SearchResult> results = searchService.search(query, k);
        return new SearchResponse(query, results.size(), results);
    }
}
