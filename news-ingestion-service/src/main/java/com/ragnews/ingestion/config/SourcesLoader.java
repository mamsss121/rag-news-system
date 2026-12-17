package com.ragnews.ingestion.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the {@code sources} list (imported from {@code config/sources.yaml}) and validates it.
 * Invalid sources are logged and skipped so one bad block does not stop the others.
 * Unknown keys (usually typos such as {@code enable} for {@code enabled}) also make a
 * source invalid, because Spring would otherwise ignore them silently.
 */
@Component
public class SourcesLoader {

    private static final Logger log = LoggerFactory.getLogger(SourcesLoader.class);

    /** Keys allowed directly under a source. {@code params} and {@code headers} are free-form maps. */
    static final List<String> SOURCE_KEYS = List.of(
            "name", "enabled", "url", "params", "headers", "schedule", "articlesPath", "responseMapping");
    /** Keys allowed under {@code responseMapping}. */
    static final List<String> MAPPING_KEYS = List.of("title", "content", "url", "timestamp");

    private static final Pattern SOURCE_PROPERTY = Pattern.compile("^sources\\[(\\d+)]\\.([^.\\[]+)(?:\\.([^.\\[]+))?");

    private final List<SourceConfig> sources;

    public SourcesLoader(Environment environment) {
        List<SourceConfig> declared = Binder.get(environment)
                .bind("sources", Bindable.listOf(SourceConfig.class))
                .orElse(List.of());
        this.sources = validate(declared, unknownKeys(environment));
        if (sources.isEmpty()) {
            log.warn("No enabled news sources configured. Check SOURCES_CONFIG / config/sources.yaml");
        } else {
            log.info("Loaded {} news source(s): {}", sources.size(),
                    sources.stream().map(SourceConfig::name).toList());
        }
    }

    public List<SourceConfig> sources() {
        return sources;
    }

    static List<SourceConfig> validate(List<SourceConfig> declared, Map<Integer, Set<String>> unknownKeys) {
        List<SourceConfig> valid = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < declared.size(); i++) {
            SourceConfig source = declared.get(i);
            List<String> problems = problems(source);
            unknownKeys.getOrDefault(i, Set.of()).forEach(key -> problems.add(describeUnknown(key)));
            if (source.name() != null && !names.add(source.name())) {
                problems.add("duplicate name");
            }
            if (!problems.isEmpty()) {
                log.error("Skipping source '{}': {}", source.name(), String.join(", ", problems));
            } else if (!source.enabled()) {
                log.info("Source '{}' is disabled", source.name());
            } else {
                source.params().forEach((key, value) -> {
                    if (value == null || value.isBlank()) {
                        log.warn("Source '{}': parameter '{}' is empty. Is its environment variable set?",
                                source.name(), key);
                    }
                });
                valid.add(source);
            }
        }
        return List.copyOf(valid);
    }

    /**
     * Finds keys under {@code sources[i]} that do not match a known setting, per source index.
     * Spring's relaxed names are accepted, e.g. {@code articles-path} for {@code articlesPath}.
     */
    static Map<Integer, Set<String>> unknownKeys(Environment environment) {
        Map<Integer, Set<String>> unknown = new TreeMap<>();
        if (!(environment instanceof ConfigurableEnvironment env)) return unknown;
        for (PropertySource<?> ps : env.getPropertySources()) {
            if (!(ps instanceof EnumerablePropertySource<?> eps)) continue;
            for (String property : eps.getPropertyNames()) {
                Matcher m = SOURCE_PROPERTY.matcher(property);
                if (!m.find()) continue;
                int index = Integer.parseInt(m.group(1));
                String key = m.group(2);
                String child = m.group(3);
                if (!isKnown(key, SOURCE_KEYS)) {
                    unknown.computeIfAbsent(index, k -> new TreeSet<>()).add(key);
                } else if (child != null && canonical(key).equals(canonical("responseMapping"))
                        && !isKnown(child, MAPPING_KEYS)) {
                    unknown.computeIfAbsent(index, k -> new TreeSet<>()).add(key + "." + child);
                }
            }
        }
        return unknown;
    }

    private static boolean isKnown(String key, List<String> known) {
        String c = canonical(key);
        return known.stream().anyMatch(k -> canonical(k).equals(c));
    }

    /** Spring relaxed binding: case, dashes and underscores do not matter. */
    private static String canonical(String key) {
        return key.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
    }

    private static String describeUnknown(String key) {
        String leaf = key.contains(".") ? key.substring(key.indexOf('.') + 1) : key;
        List<String> candidates = key.contains(".") ? MAPPING_KEYS : SOURCE_KEYS;
        String closest = null;
        int best = Integer.MAX_VALUE;
        for (String candidate : candidates) {
            int d = distance(canonical(leaf), canonical(candidate));
            if (d < best) {
                best = d;
                closest = candidate;
            }
        }
        String message = "unknown key '" + key + "'";
        return best <= 3 ? message + " (did you mean '" + closest + "'?)" : message;
    }

    /** Levenshtein edit distance, used for "did you mean" hints. */
    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[b.length()];
    }

    private static List<String> problems(SourceConfig s) {
        List<String> problems = new ArrayList<>();
        if (isBlank(s.name())) problems.add("missing name");
        if (isBlank(s.url())) problems.add("missing url");
        if (s.responseMapping() == null || isBlank(s.responseMapping().title())) {
            problems.add("missing responseMapping.title");
        }
        if (isBlank(s.schedule()) || !CronExpression.isValidExpression(s.schedule())) {
            problems.add("invalid cron schedule '" + s.schedule() + "'");
        }
        return problems;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
