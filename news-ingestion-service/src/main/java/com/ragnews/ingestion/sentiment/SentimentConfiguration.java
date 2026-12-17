package com.ragnews.ingestion.sentiment;

import com.ragnews.ingestion.config.IngestionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class SentimentConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SentimentConfiguration.class);

    /** Default analyzer. Declare your own {@link SentimentAnalyzer} bean to replace it. */
    @Bean
    @ConditionalOnMissingBean(SentimentAnalyzer.class)
    public SentimentAnalyzer lexiconSentimentAnalyzer(IngestionProperties properties) {
        Map<String, Integer> lexicon = LexiconSentimentAnalyzer.loadLexicon("/sentiment/lexicon.tsv");
        log.info("Lexicon sentiment analyzer ready ({} words, threshold {})",
                lexicon.size(), properties.sentiment().threshold());
        return new LexiconSentimentAnalyzer(lexicon, properties.sentiment().threshold());
    }
}
