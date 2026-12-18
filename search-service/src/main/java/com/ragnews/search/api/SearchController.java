package com.ragnews.search.api;

import com.ragnews.search.config.SearchProperties;
import com.ragnews.search.service.NewsSearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Semantic news search.
 *
 * <pre>GET /search?q=stock market crash&amp;page=2&amp;size=5</pre>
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
     * @param page page number, starting at 1 (the default)
     * @param size results per page, 1 to {@code search.max-size}; defaults to {@code search.default-size}
     */
    @GetMapping("/search")
    public SearchResponse search(@RequestParam("q") String q,
                                 @RequestParam(value = "page", defaultValue = "1") int page,
                                 @RequestParam(value = "size", required = false) Integer size) {
        String query = q.strip();
        if (query.isEmpty()) {
            throw new InvalidSearchRequestException("Parameter 'q' must not be blank");
        }
        if (query.length() > properties.maxQueryLength()) {
            throw new InvalidSearchRequestException(
                    "Parameter 'q' must be at most " + properties.maxQueryLength() + " characters");
        }
        int pageSize = size == null ? properties.defaultSize() : size;
        if (pageSize < 1 || pageSize > properties.maxSize()) {
            throw new InvalidSearchRequestException(
                    "Parameter 'size' must be between 1 and " + properties.maxSize());
        }
        if (page < 1) {
            throw new InvalidSearchRequestException("Parameter 'page' must be 1 or greater");
        }
        if ((long) (page - 1) * pageSize >= properties.maxResults()) {
            throw new InvalidSearchRequestException("Only the first " + properties.maxResults()
                    + " results can be paged through; use a smaller 'page'");
        }
        return SearchResponse.of(query, page, pageSize, searchService.search(query, page, pageSize));
    }
}
