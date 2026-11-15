package dev.springton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Periodically deletes unpaid invoices that have been expired for longer than
 * {@code ton.invoice-retention-days}. Paid invoices are never touched.
 *
 * <p>The job runs once a day (at midnight UTC by default). Set
 * {@code ton.invoice-retention-days=0} to disable it.
 */
public class InvoiceArchivalService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceArchivalService.class);

    private final InvoiceRepository repository;
    private final TonPaymentProperties properties;
    private final Clock clock;

    public InvoiceArchivalService(InvoiceRepository repository,
                                  TonPaymentProperties properties,
                                  Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Runs daily at 00:05 UTC. Skipped when {@code ton.invoice-retention-days} is zero.
     */
    @Scheduled(cron = "0 5 0 * * *", zone = "UTC")
    public void purgeExpired() {
        int days = properties.getInvoiceRetentionDays();
        if (days <= 0) {
            return;
        }
        Instant cutoff = clock.instant().minus(days, ChronoUnit.DAYS);
        int deleted = repository.deleteExpiredBefore(cutoff);
        if (deleted > 0) {
            log.info("Archived {} expired unpaid invoice(s) older than {} days", deleted, days);
        }
    }
}
