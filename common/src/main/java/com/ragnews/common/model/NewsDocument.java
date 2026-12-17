package com.ragnews.common.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * A news article as stored in the OpenSearch index.
 *
 * @param title     article title
 * @param content   article body or description
 * @param url       link to the original article (also used to derive the document id)
 * @param source    name of the configured API source the article came from
 * @param timestamp publication time
 * @param sentiment sentiment label
 * @param embedding vector representation of title + content
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NewsDocument(
        String title,
        String content,
        String url,
        String source,
        Instant timestamp,
        Sentiment sentiment,
        float[] embedding) {

    /** Text that is fed to the embedding model for this article. */
    public static String embeddingText(String title, String content) {
        String t = title == null ? "" : title.strip();
        String c = content == null ? "" : content.strip();
        if (t.isEmpty()) return c;
        if (c.isEmpty()) return t;
        return t + ". " + c;
    }
}
