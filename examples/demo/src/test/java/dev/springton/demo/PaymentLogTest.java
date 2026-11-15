package dev.springton.demo;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.TonPaymentSuccessEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Verifies that the PaymentLog event listener logs without throwing.
 */
class PaymentLogTest {

    @Test
    void onPaymentLogsWithoutThrowingForPaidInvoice() {
        Invoice invoice = Invoice.restore(
                "id-log", "order_log",
                new BigDecimal("5"), new BigInteger("5000000000"),
                Currency.TON, "pay-log",
                "ton://transfer/mock", "https://tonkeeper.com/transfer/mock",
                Instant.parse("2026-11-01T10:00:00Z"),
                Instant.parse("2026-11-01T10:30:00Z"),
                null, null, null, null);
        invoice.markPaid("tx-log", "evt-log", "0:" + "aa".repeat(32), Instant.parse("2026-11-01T10:05:00Z"));

        TonPaymentSuccessEvent event = new TonPaymentSuccessEvent(this, invoice, false);
        PaymentLog listener = new PaymentLog();

        assertDoesNotThrow(() -> listener.onPayment(event));
    }
}
