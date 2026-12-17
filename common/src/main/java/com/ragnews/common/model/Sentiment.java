package com.ragnews.common.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/** Sentiment label stored with every article. Serialized in lower case, e.g. {@code "positive"}. */
public enum Sentiment {
    POSITIVE, NEGATIVE, NEUTRAL;

    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static Sentiment fromValue(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
