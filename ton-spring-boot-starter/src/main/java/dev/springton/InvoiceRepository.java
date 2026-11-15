package dev.springton;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Where invoices live between restarts. The starter uses JDBC when the application has a {@code DataSource}, and memory otherwise.
 * A replacement bean is called from the request thread and from the payment listener, so it has to be safe for both.
 */
public interface InvoiceRepository {

    void save(Invoice invoice);

    Optional<Invoice> findByMemo(String memo);

    List<Invoice> findByOrderId(String orderId);

    boolean memoExists(String memo);

    /**
     * @return true when this call is the one that settles the invoice
     */
    boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt);

    /**
     * Removes invoices whose {@code expires_at} is before {@code cutoff} and that are not paid.
     * Paid invoices are kept for audit purposes regardless of age.
     *
     * @return the number of records removed
     */
    int deleteExpiredBefore(Instant cutoff);
}
