package com.ragnews.ingestion.parser;

/** The response of a source could not be read with its configured mapping. */
public class ParseException extends RuntimeException {

    public ParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
