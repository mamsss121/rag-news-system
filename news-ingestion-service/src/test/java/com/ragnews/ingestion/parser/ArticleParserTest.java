package com.ragnews.ingestion.parser;

import com.ragnews.ingestion.TestSources;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArticleParserTest {

    private static final Instant FETCHED_AT = Instant.parse("2025-01-16T00:00:00Z");
    private final ArticleParser parser = new ArticleParser();

    @Test
    void parsesNewsApiDroppingRemovedAndDuplicateArticles() {
        var result = parser.parse(TestSources.newsApi(), TestSources.resource("newsapi-response.json"), FETCHED_AT);

        assertThat(result.received()).isEqualTo(3);
        assertThat(result.articles()).singleElement().satisfies(a -> {
            assertThat(a.title()).isEqualTo("Stocks surge as inflation cools");
            assertThat(a.content()).isEqualTo("Wall Street rallied & the S&P 500 hit a record high.");
            assertThat(a.source()).isEqualTo("NewsAPI");
            assertThat(a.timestamp()).isEqualTo(Instant.parse("2025-01-15T08:00:00Z"));
            assertThat(a.id()).hasSize(64);
        });
    }

    @Test
    void parsesGuardianWithDifferentShapeUsingOnlyTheMapping() {
        var result = parser.parse(TestSources.guardian(), TestSources.resource("guardian-response.json"), FETCHED_AT);

        assertThat(result.articles()).hasSize(2);
        NewsArticle first = result.articles().get(0);
        assertThat(first.content()).isEqualTo("Thousands were forced from their homes");
        assertThat(first.url()).isEqualTo("https://www.theguardian.com/world/floods");

        NewsArticle second = result.articles().get(1);
        assertThat(second.content()).isEmpty();
        assertThat(second.timestamp()).as("unparseable date falls back to fetch time").isEqualTo(FETCHED_AT);
    }

    @Test
    void sameUrlAlwaysGivesSameId() {
        assertThat(ArticleParser.articleId("A", "https://x.com/1", "t1"))
                .isEqualTo(ArticleParser.articleId("B", "https://x.com/1", "t2"));
    }

    @Test
    void rejectsResponseWhereArticlesPathIsMissing() {
        assertThatThrownBy(() -> parser.parse(TestSources.newsApi(), "{\"status\":\"error\"}", FETCHED_AT))
                .isInstanceOf(ParseException.class);
        assertThatThrownBy(() -> parser.parse(TestSources.newsApi(), "not json", FETCHED_AT))
                .isInstanceOf(ParseException.class);
    }
}
