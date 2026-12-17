package com.ragnews.ingestion.fetcher;

/** A failed call to a news API. {@code retryable} tells whether trying again may help. */
public class FetchException extends RuntimeException {

    private final boolean retryable;

    public FetchException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
