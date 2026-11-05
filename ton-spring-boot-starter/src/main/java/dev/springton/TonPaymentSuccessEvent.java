package dev.springton;

import org.springframework.context.ApplicationEvent;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Published after a transfer has been checked and the invoice has been marked paid.
 * Listen with {@code @EventListener}.
 */
public class TonPaymentSuccessEvent extends ApplicationEvent {

    private final Invoice invoice;
    private final boolean late;

    public TonPaymentSuccessEvent(Object source, Invoice invoice, boolean late) {
        super(source);
        this.invoice = invoice;
        this.late = late;
    }

    public String getOrderId() {
        return invoice.getOrderId();
    }

    public Invoice getInvoice() {
        return invoice;
    }

    public String getTxHash() {
        return invoice.getTxHash();
    }

    public String getEventId() {
        return invoice.getEventId();
    }

    public String getSenderAddress() {
        return invoice.getSenderAddress();
    }

    public BigDecimal getAmount() {
        return invoice.getAmount();
    }

    public Currency getCurrency() {
        return invoice.getCurrency();
    }

    public Instant getPaidAt() {
        return invoice.getPaidAt();
    }

    /**
     * True when the transfer was indexed after {@link Invoice#getExpiresAt()} but still inside the grace window.
     */
    public boolean isLate() {
        return late;
    }
}
