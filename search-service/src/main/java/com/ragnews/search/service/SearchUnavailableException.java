package com.ragnews.search.service;

/** OpenSearch could not be reached or returned an error. */
public class SearchUnavailableException extends RuntimeException {

    public SearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
