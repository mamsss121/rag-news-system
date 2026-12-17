package com.ragnews.ingestion.parser;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cleans text and dates coming from different APIs into one consistent form. */
public final class TextNormalizer {

    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);");
    private static final Pattern TRUNCATION_MARKER = Pattern.compile("\\s*(…|\\.\\.\\.)?\\s*\\[\\+\\d+ chars]$");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Map<String, String> NAMED_ENTITIES = Map.of(
            "&amp;", "&", "&quot;", "\"", "&apos;", "'", "&lt;", "<", "&gt;", ">", "&nbsp;", " ");

    private TextNormalizer() {
    }

    /** Strips HTML tags and entities, the NewsAPI "[+123 chars]" marker, and extra whitespace. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String text = HTML_TAG.matcher(raw).replaceAll(" ");
        text = decodeEntities(text);
        text = TRUNCATION_MARKER.matcher(text).replaceAll("");
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }

    /** Parses ISO-8601 or RFC-1123 dates; returns null if the value cannot be read. */
    public static Instant parseTimestamp(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip();
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String decodeEntities(String text) {
        String result = text;
        for (Map.Entry<String, String> e : NAMED_ENTITIES.entrySet()) {
            result = result.replace(e.getKey(), e.getValue());
        }
        Matcher m = NUMERIC_ENTITY.matcher(result);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String code = m.group(1);
            int cp = code.startsWith("x") || code.startsWith("X")
                    ? Integer.parseInt(code.substring(1), 16)
                    : Integer.parseInt(code);
            m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
