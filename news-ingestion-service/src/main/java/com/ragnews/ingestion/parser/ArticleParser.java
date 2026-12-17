package com.ragnews.ingestion.parser;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import com.ragnews.ingestion.config.SourceConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns a raw API response into {@link NewsArticle}s using the source's JSONPath mapping.
 * Articles without a usable title are dropped; duplicates within one response are merged.
 */
@Component
public class ArticleParser {

    private static final Logger log = LoggerFactory.getLogger(ArticleParser.class);

    /** Placeholders some APIs return for deleted articles. */
    private static final Set<String> REMOVED_MARKERS = Set.of("[removed]", "[deleted]");

    private static final Configuration LENIENT = Configuration.defaultConfiguration()
            .addOptions(Option.SUPPRESS_EXCEPTIONS, Option.DEFAULT_PATH_LEAF_TO_NULL);

    /** Result of parsing one response. */
    public record ParseResult(int received, List<NewsArticle> articles) {
    }

    public ParseResult parse(SourceConfig source, String json, Instant fetchedAt) {
        List<Object> items = readItems(source, json);
        SourceConfig.ResponseMapping mapping = source.responseMapping();

        Map<String, NewsArticle> unique = new LinkedHashMap<>();
        int dropped = 0;
        for (Object item : items) {
            DocumentContext ctx = JsonPath.using(LENIENT).parse(item);
            String title = TextNormalizer.clean(read(ctx, mapping.title()));
            if (title.isEmpty() || REMOVED_MARKERS.contains(title.toLowerCase())) {
                dropped++;
                continue;
            }
            String content = TextNormalizer.clean(read(ctx, mapping.content()));
            if (REMOVED_MARKERS.contains(content.toLowerCase())) content = "";
            String url = blankToNull(read(ctx, mapping.url()));
            Instant timestamp = TextNormalizer.parseTimestamp(read(ctx, mapping.timestamp()));

            String id = articleId(source.name(), url, title);
            unique.putIfAbsent(id, new NewsArticle(id, title, content, url, source.name(),
                    timestamp != null ? timestamp : fetchedAt));
        }
        if (dropped > 0) {
            log.debug("Source '{}': dropped {} article(s) without a usable title", source.name(), dropped);
        }
        return new ParseResult(items.size(), List.copyOf(unique.values()));
    }

    private static List<Object> readItems(SourceConfig source, String json) {
        try {
            Object result = JsonPath.parse(json).read(source.articlesPath());
            if (result instanceof List<?> list) return new ArrayList<>(list);
            throw new ParseException("articlesPath '" + source.articlesPath() + "' of source '"
                    + source.name() + "' does not point to an array", null);
        } catch (ParseException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ParseException("Cannot read response of source '" + source.name() + "' at '"
                    + source.articlesPath() + "': " + e.getMessage(), e);
        }
    }

    private static String read(DocumentContext ctx, String path) {
        if (path == null || path.isBlank()) return null;
        Object value = ctx.read(path);
        return value == null ? null : value.toString();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** SHA-256 of the URL, or of source + title when there is no URL. */
    static String articleId(String source, String url, String title) {
        String key = url != null ? url : source + "|" + title;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
