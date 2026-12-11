package com.sasha.urlshortener.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Optional;

@Component
public class ClickFlushJob {

    private static final Logger log = LoggerFactory.getLogger(ClickFlushJob.class);

    private final ClickCounter clickCounter;
    private final LinkClickRepository linkClickRepository;
    private final TransactionTemplate transactionTemplate;

    public ClickFlushJob(ClickCounter clickCounter,
                         LinkClickRepository linkClickRepository,
                         TransactionTemplate transactionTemplate) {
        this.clickCounter = clickCounter;
        this.linkClickRepository = linkClickRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @Scheduled(fixedDelayString = "${app.clicks.flush-interval-ms}")
    public void flush() {
        Optional<String> batch = clickCounter.claimBatch();
        if (batch.isEmpty()) {
            return;
        }
        String batchKey = batch.get();
        Map<String, Long> counts = clickCounter.readBatch(batchKey);

        try {
            transactionTemplate.executeWithoutResult(status ->
                    counts.forEach(linkClickRepository::addClicks));
            clickCounter.deleteBatch(batchKey);
            log.info("Flushed clicks for {} links", counts.size());
        } catch (RuntimeException e) {
            log.error("Click flush failed, returning {} counters to Redis", counts.size(), e);
            clickCounter.restoreBatch(batchKey, counts);
        }
    }
}