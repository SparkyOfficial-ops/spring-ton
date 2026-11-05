package dev.springton;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A bill the payer settles by sending one transfer with {@link #getMemo()} in the comment.
 * {@link #getStatus()} follows the payment. The same instance is updated when the listener accepts a transfer.
 */
public final class Invoice {

    private final String id;
    private final String orderId;
    private final BigDecimal amount;
    private final BigInteger amountUnits;
    private final Currency currency;
    private final String memo;
    private final String paymentLink;
    private final String tonkeeperLink;
    private final byte[] qrPng;
    private final String qrDataUri;
    private final Instant createdAt;
    private final Instant expiresAt;

    private String txHash;
    private String eventId;
    private String senderAddress;
    private Instant paidAt;

    /**
     * Rebuilds an invoice loaded from a store. The QR is generated again from {@code paymentLink}.
     */
    public static Invoice restore(String id,
                                  String orderId,
                                  BigDecimal amount,
                                  BigInteger amountUnits,
                                  Currency currency,
                                  String memo,
                                  String paymentLink,
                                  String tonkeeperLink,
                                  Instant createdAt,
                                  Instant expiresAt,
                                  String txHash,
                                  String eventId,
                                  String senderAddress,
                                  Instant paidAt) {
        byte[] qr = QrCodes.png(paymentLink);
        Invoice invoice = new Invoice(id, orderId, amount, amountUnits, currency, memo, paymentLink, tonkeeperLink, qr, QrCodes.dataUri(qr), createdAt, expiresAt);
        if (paidAt != null) {
            invoice.markPaid(txHash, eventId, senderAddress, paidAt);
        }
        return invoice;
    }

    Invoice(String id,
            String orderId,
            BigDecimal amount,
            BigInteger amountUnits,
            Currency currency,
            String memo,
            String paymentLink,
            String tonkeeperLink,
            byte[] qrPng,
            String qrDataUri,
            Instant createdAt,
            Instant expiresAt) {
        this.id = id;
        this.orderId = orderId;
        this.amount = amount;
        this.amountUnits = amountUnits;
        this.currency = currency;
        this.memo = memo;
        this.paymentLink = paymentLink;
        this.tonkeeperLink = tonkeeperLink;
        this.qrPng = qrPng;
        this.qrDataUri = qrDataUri;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigInteger getAmountUnits() {
        return amountUnits;
    }

    public Currency getCurrency() {
        return currency;
    }

    public String getMemo() {
        return memo;
    }

    public String getPaymentLink() {
        return paymentLink;
    }

    public String getTonkeeperLink() {
        return tonkeeperLink;
    }

    public byte[] getQrPng() {
        return qrPng.clone();
    }

    public String getQrDataUri() {
        return qrDataUri;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public synchronized InvoiceStatus getStatus() {
        if (paidAt != null) {
            return InvoiceStatus.PAID;
        }
        if (Instant.now().isAfter(expiresAt)) {
            return InvoiceStatus.EXPIRED;
        }
        return InvoiceStatus.PENDING;
    }

    public synchronized boolean isPaid() {
        return paidAt != null;
    }

    public synchronized String getTxHash() {
        return txHash;
    }

    public synchronized String getEventId() {
        return eventId;
    }

    public synchronized String getSenderAddress() {
        return senderAddress;
    }

    public synchronized Instant getPaidAt() {
        return paidAt;
    }

    public boolean acceptsPaymentAt(Instant paidAt, Duration skew, Duration grace) {
        if (isPaid()) {
            return false;
        }
        if (paidAt.isBefore(createdAt.minus(skew))) {
            return false;
        }
        return !paidAt.isAfter(expiresAt.plus(grace));
    }

    public boolean isLate(Instant paidAt) {
        return paidAt.isAfter(expiresAt);
    }

    /**
     * @return true when this call is the one that settles the invoice
     */
    public synchronized boolean markPaid(String txHash, String eventId, String senderAddress, Instant paidAt) {
        if (this.paidAt != null) {
            return false;
        }
        this.txHash = txHash;
        this.eventId = eventId;
        this.senderAddress = senderAddress;
        this.paidAt = paidAt;
        return true;
    }

    @Override
    public String toString() {
        return "Invoice{orderId=" + orderId + ", amount=" + amount + " " + currency + ", memo=" + memo + ", status=" + getStatus() + "}";
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Invoice invoice)) {
            return false;
        }
        return id.equals(invoice.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
