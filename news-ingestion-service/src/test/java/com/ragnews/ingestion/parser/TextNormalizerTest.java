package com.ragnews.ingestion.parser;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TextNormalizerTest {

    @Test
    void stripsHtmlEntitiesAndTruncationMarker() {
        assertThat(TextNormalizer.clean("<p>Rock &amp; roll&#39;s  <b>back</b></p>")).isEqualTo("Rock & roll's back");
        assertThat(TextNormalizer.clean("The market rose sharply… [+1234 chars]")).isEqualTo("The market rose sharply");
        assertThat(TextNormalizer.clean(null)).isEmpty();
    }

    @Test
    void parsesCommonDateFormats() {
        Instant expected = Instant.parse("2025-01-15T08:00:00Z");
        assertThat(TextNormalizer.parseTimestamp("2025-01-15T08:00:00Z")).isEqualTo(expected);
        assertThat(TextNormalizer.parseTimestamp("2025-01-15T09:00:00+01:00")).isEqualTo(expected);
        assertThat(TextNormalizer.parseTimestamp("Wed, 15 Jan 2025 08:00:00 GMT")).isEqualTo(expected);
        assertThat(TextNormalizer.parseTimestamp("yesterday")).isNull();
    }
}
