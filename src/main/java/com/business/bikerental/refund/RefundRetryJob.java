package com.business.bikerental.refund;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Picks up refunds that were not sent (gateway down, server restarted mid-call). RefundService makes this safe to repeat. */
@Component
public class RefundRetryJob {
    private static final Logger log = LoggerFactory.getLogger(RefundRetryJob.class);
    private final RefundService refunds;

    public RefundRetryJob(RefundService refunds) {
        this.refunds = refunds;
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 90_000)
    public void run() {
        try {
            for (Long id : refunds.retryable()) refunds.execute(id);
        } catch (RuntimeException e) {
            log.error("Refund retry run failed", e);
        }
    }
}
