package com.ragnews.ingestion.sentiment;

import com.ragnews.common.model.Sentiment;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Word-list sentiment: sums the score of every known word, flipping the sign of words that
 * follow a negation ("not", "no", "never", "won't" ...) within a short window. A total at or
 * above {@code threshold} is positive, at or below {@code -threshold} negative, else neutral.
 */
public class LexiconSentimentAnalyzer implements SentimentAnalyzer {

    private static final Pattern TOKEN = Pattern.compile("[a-z]+(?:['’-][a-z]+)*");
    private static final Set<String> NEGATORS = Set.of(
            "not", "no", "never", "without", "nor", "cannot", "neither", "hardly", "barely");
    private static final int NEGATION_WINDOW = 3;

    private final Map<String, Integer> lexicon;
    private final int threshold;

    public LexiconSentimentAnalyzer(Map<String, Integer> lexicon, int threshold) {
        this.lexicon = Map.copyOf(lexicon);
        this.threshold = threshold;
    }

    @Override
    public Sentiment analyze(String text) {
        int score = score(text);
        if (score >= threshold) return Sentiment.POSITIVE;
        if (score <= -threshold) return Sentiment.NEGATIVE;
        return Sentiment.NEUTRAL;
    }

    /** Raw lexicon score of a text; exposed for tests and debugging. */
    public int score(String text) {
        if (text == null || text.isBlank()) return 0;
        Matcher m = TOKEN.matcher(text.toLowerCase(Locale.ROOT));
        int total = 0;
        int negatedTokensLeft = 0;
        while (m.find()) {
            String token = m.group().replace('’', '\'');
            if (isNegator(token)) {
                negatedTokensLeft = NEGATION_WINDOW;
                continue;
            }
            Integer value = lexicon.get(token);
            if (value != null) {
                total += negatedTokensLeft > 0 ? -value : value;
                negatedTokensLeft = 0;
            } else if (negatedTokensLeft > 0) {
                negatedTokensLeft--;
            }
        }
        return total;
    }

    private static boolean isNegator(String token) {
        return NEGATORS.contains(token) || token.endsWith("n't");
    }

    /** Loads a {@code word<TAB>score} file from the classpath; lines starting with # are comments. */
    public static Map<String, Integer> loadLexicon(String resource) {
        Map<String, Integer> lexicon = new HashMap<>();
        try (InputStream in = LexiconSentimentAnalyzer.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("Missing classpath resource " + resource);
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length != 2) throw new IllegalArgumentException("Bad lexicon line: " + line);
                lexicon.put(parts[0].toLowerCase(Locale.ROOT), Integer.parseInt(parts[1]));
            }
            return lexicon;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
