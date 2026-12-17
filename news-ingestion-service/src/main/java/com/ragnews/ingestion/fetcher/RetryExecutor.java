package com.ragnews.ingestion.fetcher;

import com.ragnews.ingestion.config.IngestionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runs an action, retrying retryable failures with exponential backoff. */
@Component
public class RetryExecutor {

    private static final Logger log = LoggerFactory.getLogger(RetryExecutor.class);

    /** Abstraction over Thread.sleep so tests do not have to wait. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final IngestionProperties.Retry policy;
    private final Sleeper sleeper;

    @Autowired
    public RetryExecutor(IngestionProperties properties) {
        this(properties.retry(), Thread::sleep);
    }

    public RetryExecutor(IngestionProperties.Retry policy, Sleeper sleeper) {
        this.policy = policy;
        this.sleeper = sleeper;
    }

    /**
     * @param operation   description used in log messages
     * @param action      the work to run
     * @param isRetryable decides whether a failure is worth another attempt
     * @return the action's result
     * @throws RuntimeException the last failure, once attempts are used up or it is not retryable
     */
    public <T> T execute(String operation, Supplier<T> action, Predicate<RuntimeException> isRetryable) {
        long backoff = policy.initialBackoff().toMillis();
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (RuntimeException e) {
                if (!isRetryable.test(e) || attempt >= policy.maxAttempts()) {
                    throw e;
                }
                log.warn("{} failed (attempt {}/{}): {}. Retrying in {} ms",
                        operation, attempt, policy.maxAttempts(), e.getMessage(), backoff);
                pause(backoff, e);
                backoff = Math.round(backoff * policy.multiplier());
            }
        }
    }

    private void pause(long millis, RuntimeException failure) {
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            failure.addSuppressed(ie);
            throw failure;
        }
    }
}
