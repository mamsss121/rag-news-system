package com.ragnews.search.api;

/** The search request has invalid parameters (HTTP 400). */
public class InvalidSearchRequestException extends RuntimeException {

    public InvalidSearchRequestException(String message) {
        super(message);
    }
}
