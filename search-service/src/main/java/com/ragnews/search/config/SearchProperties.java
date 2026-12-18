package com.ragnews.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Search API limits, bound from {@code search.*}.
 *
 * @param defaultSize     results returned when {@code size} is not given
 * @param maxSize         largest allowed {@code size}
 * @param maxResults      how many of the nearest articles can be paged through in total
 * @param maxQueryLength  longest allowed query, in characters
 */
@ConfigurationProperties(prefix = "search")
public record SearchProperties(int defaultSize, int maxSize, int maxResults, int maxQueryLength) {

    public SearchProperties {
        defaultSize = defaultSize <= 0 ? 10 : defaultSize;
        maxSize = maxSize <= 0 ? 50 : maxSize;
        maxResults = Math.max(maxResults <= 0 ? 200 : maxResults, maxSize);
        maxQueryLength = maxQueryLength <= 0 ? 500 : maxQueryLength;
    }
}
