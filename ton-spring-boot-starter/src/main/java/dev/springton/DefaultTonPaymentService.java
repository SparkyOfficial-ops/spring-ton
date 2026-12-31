package dev.springton;

import dev.springton.address.KnownAssets;
import dev.springton.address.TonAddress;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class DefaultTonPaymentService implements TonPaymentService {

    /*
     * LOCKING NOTE
     * ------------
     * createInvoice and findByOrderId take a lock on `repository` to make
     * the read-then-write sequence atomic within a single JVM. This is
     * sufficient for a single-instance deployment.
     *
     * For horizontal scaling (multiple pods sharing the same database) the
     * application must replace InvoiceRepository with its own implementation
     * that uses a database-level advisory lock or an optimistic UPSERT to
     * prevent duplicate invoices for the same order. The in-memory and JDBC
     * stores provided by this starter do NOT coordinate across JVM boundaries.
     */

    private final TonPaymentProperties properties;
    private final InvoiceRepository repository;
    private final Clock clock;
    private final TonAddress merchant;
    private final PaymentLinks links;
    private final MemoGenerator memos = new MemoGenerator();

    public DefaultTonPaymentService(TonPaymentProperties properties, InvoiceRepository repository, Clock clock) {
        this.properties = properties;
        this.repository = repository;
        this.clock = clock;
        if (properties.getMerchantWallet() == null || properties.getMerchantWallet().isBlank()) {
            throw new TonPaymentException("ton.merchant-wallet is required");
        }
        this.merchant = TonAddress.parse(properties.getMerchantWallet());
        TonAddress usdt = KnownAssets.usdtMaster(properties.getNetwork() == Network.TESTNET, properties.getUsdtMaster());
        this.links = new PaymentLinks(merchant, usdt, properties.getNetwork() == Network.TESTNET);
    }

    @Override
    public Invoice createInvoice(BigDecimal amount, Currency currency, String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("orderId is required");
        }
        if (currency == null) {
            throw new IllegalArgumentException("currency is required");
        }
        if (properties.getAcceptedAssets() == null || !properties.getAcceptedAssets().contains(currency)) {
            throw new TonPaymentException(currency + " is not in ton.accepted-assets");
        }
        BigInteger units = AssetUnits.toBaseUnits(amount, currency.decimals());
        synchronized (repository) {
            return createInvoiceLocked(orderId, amount, currency, units);
        }
    }

    // Caller must hold the lock on `repository`.
    private Invoice createInvoiceLocked(String orderId, BigDecimal amount, Currency currency, BigInteger units) {
        Instant now = clock.instant();
        List<Invoice> existingInvoices = repository.findByOrderId(orderId);
        for (Invoice existing : existingInvoices) {
            if (existing.isPaid()) {
                throw new TonPaymentException("Order " + orderId + " is already paid");
            }
        }
        Duration grace = properties.getExpiryGrace() == null ? Duration.ZERO : properties.getExpiryGrace();
        Optional<Invoice> open = existingInvoices.stream()
                .filter(invoice -> !invoice.isPaid() && !now.isAfter(invoice.getExpiresAt().plus(grace)))
                .max(Comparator.comparing(Invoice::getCreatedAt));
        if (open.isPresent()) {
            Invoice invoice = open.get();
            if (invoice.getCurrency() != currency || invoice.getAmountUnits().compareTo(units) != 0) {
                throw new TonPaymentException("Order " + orderId + " already has an open invoice for a different amount");
            }
            return invoice;
        }
        Instant createdAt = now;
        String memo = memos.next(repository::memoExists);
        String paymentLink = links.tonLink(currency, units, memo);
        String tonkeeperLink = links.tonkeeperLink(currency, units, memo);
        Invoice invoice = new Invoice(
                UUID.randomUUID().toString(),
                orderId,
                amount,
                units,
                currency,
                memo,
                paymentLink,
                tonkeeperLink,
                null,
                null,
                createdAt,
                createdAt.plus(properties.getInvoiceTtl()),
                clock);
        repository.save(invoice);
        return invoice;
    }

    @Override
    public Optional<Invoice> findByOrderId(String orderId) {
        synchronized (repository) {
            return repository.findByOrderId(orderId).stream()
                    .max(Comparator.comparing(Invoice::getCreatedAt));
        }
    }
}
