package com.ragnews.ingestion.pipeline;

import com.ragnews.common.embedding.EmbeddingService;
import com.ragnews.common.model.NewsDocument;
import com.ragnews.common.model.Sentiment;
import com.ragnews.ingestion.config.SourceConfig;
import com.ragnews.ingestion.fetcher.FetchException;
import com.ragnews.ingestion.fetcher.NewsFetcher;
import com.ragnews.ingestion.metrics.MetricsRecorder;
import com.ragnews.ingestion.metrics.RunStats;
import com.ragnews.ingestion.parser.ArticleParser;
import com.ragnews.ingestion.parser.NewsArticle;
import com.ragnews.ingestion.parser.ParseException;
import com.ragnews.ingestion.sentiment.SentimentAnalyzer;
import com.ragnews.ingestion.storage.NewsWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs one source through the pipeline: fetch → parse → sentiment → embed → store → metrics.
 * A failure in one source never affects the others, and metrics are written after every run,
 * including failed ones.
 */
@Service
public class IngestionPipeline {

    private static final Logger log = LoggerFactory.getLogger(IngestionPipeline.class);
    private static final int BATCH_SIZE = 32;

    private final NewsFetcher fetcher;
    private final ArticleParser parser;
    private final SentimentAnalyzer sentimentAnalyzer;
    private final EmbeddingService embeddingService;
    private final NewsWriter writer;
    private final MetricsRecorder metrics;
    private final Clock clock = Clock.systemUTC();
    private final Map<String, ReentrantLock> runningSources = new ConcurrentHashMap<>();

    public IngestionPipeline(NewsFetcher fetcher, ArticleParser parser, SentimentAnalyzer sentimentAnalyzer,
                             EmbeddingService embeddingService, NewsWriter writer, MetricsRecorder metrics) {
        this.fetcher = fetcher;
        this.parser = parser;
        this.sentimentAnalyzer = sentimentAnalyzer;
        this.embeddingService = embeddingService;
        this.writer = writer;
        this.metrics = metrics;
    }

    /** Ingests one source. Skips the run if the same source is still being ingested. */
    public RunStats run(SourceConfig source) {
        ReentrantLock lock = runningSources.computeIfAbsent(source.name(), k -> new ReentrantLock());
        if (!lock.tryLock()) {
            log.warn("Source '{}' is still being ingested; skipping this run", source.name());
            return new RunStats(source.name());
        }
        try {
            return doRun(source);
        } finally {
            lock.unlock();
        }
    }

    private RunStats doRun(SourceConfig source) {
        Instant start = Instant.now(clock);
        RunStats stats = new RunStats(source.name());
        try {
            List<NewsArticle> articles = fetchArticles(source, start, stats);
            for (int from = 0; from < articles.size(); from += BATCH_SIZE) {
                processBatch(source, articles.subList(from, Math.min(from + BATCH_SIZE, articles.size())), stats);
            }
        } finally {
            metrics.record(stats);
            log.info("Source '{}' done in {} ms: {}", source.name(),
                    Duration.between(start, Instant.now(clock)).toMillis(), stats);
        }
        return stats;
    }

    /**
     * Calls the source API and reads its response. Only failures in here count as
     * {@code failed_requests}; the run then has no articles to process.
     */
    private List<NewsArticle> fetchArticles(SourceConfig source, Instant fetchedAt, RunStats stats) {
        try {
            String body = fetcher.fetch(source);
            ArticleParser.ParseResult parsed = parser.parse(source, body, fetchedAt);
            stats.addFetched(parsed.received());
            log.info("Source '{}': received {} article(s), {} usable after normalization",
                    source.name(), parsed.received(), parsed.articles().size());
            return parsed.articles();
        } catch (FetchException | ParseException e) {
            stats.addFailedRequest();
            log.error("Source '{}': request failed: {}", source.name(), e.getMessage());
        } catch (RuntimeException e) {
            stats.addFailedRequest();
            log.error("Source '{}': request failed with an unexpected error", source.name(), e);
        }
        return List.of();
    }

    /**
     * Processes one batch. If it fails, its articles count as {@code index_failures}, because they
     * were fetched but not stored, and the next batch is still attempted.
     */
    private void processBatch(SourceConfig source, List<NewsArticle> batch, RunStats stats) {
        try {
            NewsWriter.WriteResult result = writer.write(toDocuments(batch, stats));
            stats.addIndexed(result.indexed(), result.failed());
        } catch (RuntimeException e) {
            stats.addIndexed(0, batch.size());
            log.error("Source '{}': could not store a batch of {} article(s)", source.name(), batch.size(), e);
        }
    }

    private Map<String, NewsDocument> toDocuments(List<NewsArticle> batch, RunStats stats) {
        List<String> texts = batch.stream()
                .map(a -> NewsDocument.embeddingText(a.title(), a.content()))
                .toList();
        List<float[]> vectors = embeddingService.embedAll(texts);

        Map<String, NewsDocument> documents = new LinkedHashMap<>();
        for (int i = 0; i < batch.size(); i++) {
            NewsArticle a = batch.get(i);
            Sentiment sentiment = sentimentAnalyzer.analyze(texts.get(i));
            stats.addSentiment(sentiment);
            documents.put(a.id(), new NewsDocument(a.title(), a.content(), a.url(), a.source(),
                    a.timestamp(), sentiment, vectors.get(i)));
        }
        return documents;
    }
}
