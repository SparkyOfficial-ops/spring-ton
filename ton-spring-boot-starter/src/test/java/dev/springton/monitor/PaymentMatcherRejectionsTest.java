package dev.springton.monitor;

import dev.springton.Currency;
import dev.springton.InMemoryInvoiceRepository;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.address.KnownAssets;
import dev.springton.address.TonAddress;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentMatcherRejectionsTest {

    private final TonAddress merchant = TonAddress.parse("0:" + "ab".repeat(32));
    private final TonAddress usdtMaster = TonAddress.parse(KnownAssets.USDT_MAINNET);
    private final TonAddress jettonWallet = TonAddress.parse("0:" + "cd".repeat(32));
    private final TonAddress sender = TonAddress.parse("0:" + "11".repeat(32));

    @Test
    void scamTransferIsRejected() {
        InvoiceRepository repo = new InMemoryInvoiceRepository();
        Invoice invoice = pendingInvoice(repo, "order-scam", Currency.TON, "1500000000");
        IncomingPayment scam = tonPayment(invoice.getMemo(), 1_500_000_000L, true, false);
        PaymentMatcher.Report report = match(List.of(scam), repo);
        assertTrue(report.accepted().isEmpty());
        assertEquals(1, report.rejected().size());
    }

    @Test
    void wrongRecipientIsRejected() {
        InvoiceRepository repo = new InMemoryInvoiceRepository();
        Invoice invoice = pendingInvoice(repo, "order-recipient", Currency.TON, "1000000000");
        TonAddress wrongMerchant = TonAddress.parse("0:" + "ff".repeat(32));
        IncomingPayment payment = new IncomingPayment(
                "evt-1", "tx-1", 1000L, Instant.now().getEpochSecond(),
                false, false, "ok", IncomingPayment.Kind.TON,
                new BigInteger("1000000000"), invoice.getMemo(),
                sender, wrongMerchant, null, null, null);
        PaymentMatcher.Report report = match(List.of(payment), repo);
        assertTrue(report.accepted().isEmpty());
        assertEquals(1, report.rejected().size());
    }

    @Test
    void underpaymentIsRejected() {
        InvoiceRepository repo = new InMemoryInvoiceRepository();
        Invoice invoice = pendingInvoice(repo, "order-under", Currency.TON, "1000000000");
        IncomingPayment payment = tonPayment(invoice.getMemo(), 999_999_999L, false, false);
        PaymentMatcher.Report report = match(List.of(payment), repo);
        assertTrue(report.accepted().isEmpty());
        assertEquals(1, report.rejected().size());
    }

    @Test
    void inProgressPaymentIsSkipped() {
        InvoiceRepository repo = new InMemoryInvoiceRepository();
        Invoice invoice = pendingInvoice(repo, "order-ip", Currency.TON, "1000000000");
        IncomingPayment payment = tonPayment(invoice.getMemo(), 1_000_000_000L, false, true);
        PaymentMatcher.Report report = match(List.of(payment), repo);
        assertTrue(report.accepted().isEmpty());
        assertTrue(report.rejected().isEmpty(), "in-progress payments are silently skipped, not rejected");
    }

    @Test
    void unknownMemoIsIgnored() {
        InvoiceRepository repo = new InMemoryInvoiceRepository();
        IncomingPayment payment = tonPayment("pay-unknown", 1_000_000_000L, false, false);
        PaymentMatcher.Report report = match(List.of(payment), repo);
        assertTrue(report.accepted().isEmpty());
        assertTrue(report.rejected().isEmpty());
    }

    // ---- helpers ----

    private Invoice pendingInvoice(InvoiceRepository repo, String orderId, Currency currency, String units) {
        Invoice invoice = new Invoice(
                orderId + "-id", orderId,
                new BigDecimal("1"), new BigInteger(units),
                currency, "pay-" + orderId,
                "ton://transfer/mock", "https://tonkeeper.com/transfer/mock",
                new byte[8], "data:image/png;base64,mock",
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(1800));
        repo.save(invoice);
        return invoice;
    }

    private IncomingPayment tonPayment(String memo, long nanotons, boolean scam, boolean inProgress) {
        return new IncomingPayment(
                "evt-" + memo, "tx-" + memo, 1000L, Instant.now().getEpochSecond(),
                inProgress, scam, "ok", IncomingPayment.Kind.TON,
                BigInteger.valueOf(nanotons), memo,
                sender, merchant, null, null, null);
    }

    private PaymentMatcher.Report match(List<IncomingPayment> payments, InvoiceRepository repo) {
        return PaymentMatcher.match(payments, repo, merchant, usdtMaster, jettonWallet,
                false, Duration.ofMinutes(2), Duration.ofMinutes(3));
    }
}
