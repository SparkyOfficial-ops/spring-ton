package dev.springton.monitor;

import com.fasterxml.jackson.databind.JsonNode;
import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.ListenerMode;
import dev.springton.Network;
import dev.springton.TonPaymentProperties;
import dev.springton.TonPaymentSuccessEvent;
import dev.springton.address.KnownAssets;
import dev.springton.address.TonAddress;
import dev.springton.api.TonApiClient;
import dev.springton.api.TonApiWebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.SmartLifecycle;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class TonPaymentMonitor implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TonPaymentMonitor.class);
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 50;

    private final TonPaymentProperties properties;
    private final TonApiClient client;
    private final InvoiceRepository repository;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;
    private final TonAddress merchant;
    private final TonAddress usdtMaster;
    private final boolean acceptsUsdt;
    private ScheduledExecutorService executor;
    private TonApiWebSocket webSocket;
    private TonAddress usdtWallet;
    private boolean warnedAboutWallet;
    private boolean bootstrapped;
    private long cursor = -1;
    private volatile boolean running;
    private final AtomicBoolean checkQueued = new AtomicBoolean();

    public TonPaymentMonitor(TonPaymentProperties properties,
                             TonApiClient client,
                             InvoiceRepository repository,
                             ApplicationEventPublisher publisher,
                             Clock clock) {
        this.properties = properties;
        this.client = client;
        this.repository = repository;
        this.publisher = publisher;
        this.clock = clock;
        this.merchant = TonAddress.parse(properties.getMerchantWallet());
        this.usdtMaster = KnownAssets.usdtMaster(properties.getNetwork() == Network.TESTNET, properties.getUsdtMaster());
        this.acceptsUsdt = properties.getAcceptedAssets() != null && properties.getAcceptedAssets().contains(Currency.USDT);
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "ton-payment-monitor");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::checkQuietly, 0, properties.resolvedPollInterval().toMillis(), TimeUnit.MILLISECONDS);
        if (properties.getListener() == ListenerMode.WEBSOCKET) {
            webSocket = new TonApiWebSocket(properties.resolvedApiBaseUrl(), properties.getApiKey(), this::signal);
            webSocket.start(merchant.toRaw());
        }
        log.info("Listening for TON payments on {} via {}", merchant.toRaw(), properties.getListener());
    }

    @Override
    public void stop() {
        running = false;
        if (webSocket != null) {
            webSocket.stop();
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /**
     * Reads TonAPI immediately. Safe to call from a test or an admin endpoint.
     */
    public void checkNow() {
        checkQuietly();
    }

    private void signal() {
        ScheduledExecutorService current = executor;
        if (!running || current == null || current.isShutdown()) {
            return;
        }
        if (!checkQueued.compareAndSet(false, true)) {
            return;
        }
        try {
            current.execute(() -> {
                checkQueued.set(false);
                checkQuietly();
            });
        } catch (RejectedExecutionException e) {
            checkQueued.set(false);
        }
    }

    private void checkQuietly() {
        synchronized (this) {
            try {
                reconcile();
            } catch (Exception e) {
                log.warn("TON payment check failed: {}", e.toString());
                log.debug("TON payment check failed", e);
            }
        }
    }

    private void reconcile() {
        try {
            ensureUsdtWallet();
        } catch (Exception e) {
            log.warn("Could not resolve the merchant USDT wallet, TON payments continue: {}", e.toString());
            log.debug("Could not resolve the merchant USDT wallet", e);
        }
        if (!bootstrapped) {
            backfill();
            bootstrapped = true;
            return;
        }
        if (cursor < 0) {
            consume(client.getEvents(merchant.toRaw(), null, null, "desc", PAGE_SIZE));
            return;
        }
        long after = cursor;
        long highestSeen = cursor;
        Long heldRevisit = null;
        while (true) {
            JsonNode body = client.getEvents(merchant.toRaw(), after, null, "asc", PAGE_SIZE);
            int rawCount = rawEventCount(body);
            if (rawCount == 0) {
                break;
            }
            List<IncomingPayment> payments = EventParser.parse(body);
            apply(ready(payments));
            long pageHighest = highestLogicalTime(body);
            highestSeen = Math.max(highestSeen, pageHighest);
            for (IncomingPayment payment : payments) {
                highestSeen = Math.max(highestSeen, payment.logicalTime());
            }
            Long pageRevisit = revisitOf(payments);
            if (pageRevisit != null) {
                heldRevisit = heldRevisit == null ? pageRevisit : Math.min(heldRevisit, pageRevisit);
            }
            applyCursor(highestSeen, heldRevisit);
            if (rawCount < PAGE_SIZE) {
                break;
            }
            if (pageHighest == Long.MIN_VALUE || pageHighest <= after) {
                break;
            }
            after = pageHighest;
        }
    }

    private void backfill() {
        Long before = null;
        long cutoff = clock.instant().minus(properties.getStartupLookback()).getEpochSecond();
        for (int page = 0; page < MAX_PAGES; page++) {
            JsonNode body = client.getEvents(merchant.toRaw(), null, before, "desc", PAGE_SIZE);
            // Count raw events (not just recognised transfers) so a page of non-payment
            // transactions does not prematurely stop the history scan.
            //
            // Background: TonAPI returns all account events (contract deploys, NFT moves,
            // jetton mints, etc.) in the same stream. EventParser.parse() silently drops
            // unknown action types. If a wallet has many such events, using
            // payments.size() < PAGE_SIZE as the stop condition causes backfill to abort
            // after the very first page even when older invoices might still be unmatched.
            int rawEventCount = rawEventCount(body);
            List<IncomingPayment> payments = EventParser.parse(body);
            if (rawEventCount == 0) {
                break;
            }
            apply(ready(payments));
            advanceCursor(payments, highestLogicalTime(body));
            // Page forward from the raw event list. payments is empty when the page is
            // only deploys, withdrawals, NFT moves or swaps, and a cursor taken from it
            // would stay at Long.MAX_VALUE and reread the newest page forever.
            long oldestTime = oldestTimestamp(body);
            long oldestLt = oldestLogicalTime(body);
            if (rawEventCount < PAGE_SIZE || oldestTime < cutoff) {
                break;
            }
            if (oldestLt == Long.MAX_VALUE || (before != null && oldestLt >= before)) {
                break;
            }
            before = oldestLt;
        }
    }

    /** Returns the number of events in the TonAPI response body, regardless of their action type. */
    static int rawEventCount(JsonNode body) {
        JsonNode events = events(body);
        return events == null ? 0 : events.size();
    }

    /** Smallest {@code timestamp} on the page, or {@link Long#MAX_VALUE} when none is present. */
    static long oldestTimestamp(JsonNode body) {
        return oldestNumber(body, "timestamp");
    }

    /** Smallest {@code lt} on the page, or {@link Long#MAX_VALUE} when none is present. */
    static long oldestLogicalTime(JsonNode body) {
        return oldestNumber(body, "lt");
    }

    /** Largest {@code lt} on the page, or {@link Long#MIN_VALUE} when none is present. */
    static long highestLogicalTime(JsonNode body) {
        JsonNode events = events(body);
        long highest = Long.MIN_VALUE;
        if (events == null) {
            return highest;
        }
        for (JsonNode event : events) {
            JsonNode value = event.get("lt");
            if (value == null || value.isNull()) {
                continue;
            }
            Long parsed = longValue(value);
            if (parsed != null) {
                highest = Math.max(highest, parsed);
            }
        }
        return highest;
    }

    private static long oldestNumber(JsonNode body, String field) {
        JsonNode events = events(body);
        long oldest = Long.MAX_VALUE;
        if (events == null) {
            return oldest;
        }
        for (JsonNode event : events) {
            JsonNode value = event.get(field);
            if (value == null || value.isNull()) {
                continue;
            }
            Long parsed = longValue(value);
            if (parsed != null) {
                oldest = Math.min(oldest, parsed);
            }
        }
        return oldest;
    }

    private static Long longValue(JsonNode value) {
        if (value.isNumber()) {
            return value.asLong();
        }
        if (value.isTextual()) {
            try {
                return Long.parseLong(value.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static JsonNode events(JsonNode body) {
        if (body == null) {
            return null;
        }
        JsonNode events = body.get("events");
        return (events != null && events.isArray()) ? events : null;
    }

    private void consume(JsonNode body) {
        List<IncomingPayment> payments = EventParser.parse(body);
        apply(ready(payments));
        advanceCursor(payments, highestLogicalTime(body));
    }

    private List<IncomingPayment> ready(List<IncomingPayment> payments) {
        if (!acceptsUsdt || usdtWallet != null) {
            return payments;
        }
        List<IncomingPayment> ready = new ArrayList<>();
        for (IncomingPayment payment : payments) {
            if (payment.kind() != IncomingPayment.Kind.JETTON) {
                ready.add(payment);
            }
        }
        return ready;
    }

    private void advanceCursor(List<IncomingPayment> payments, long rawHighest) {
        long highest = Math.max(cursor, rawHighest);
        for (IncomingPayment payment : payments) {
            highest = Math.max(highest, payment.logicalTime());
        }
        applyCursor(highest, revisitOf(payments));
    }

    private Long revisitOf(List<IncomingPayment> payments) {
        boolean holdJettons = acceptsUsdt && usdtWallet == null;
        Long revisit = null;
        for (IncomingPayment payment : payments) {
            boolean hold = payment.inProgress() || (holdJettons && payment.kind() == IncomingPayment.Kind.JETTON);
            if (hold) {
                revisit = revisit == null ? payment.logicalTime() : Math.min(revisit, payment.logicalTime());
            }
        }
        return revisit;
    }

    private void applyCursor(long highest, Long revisit) {
        if (revisit != null) {
            long held = revisit - 1;
            cursor = highest >= 0 ? Math.min(highest, held) : held;
        } else if (highest >= 0) {
            cursor = highest;
        }
    }

    private void apply(List<IncomingPayment> payments) {
        PaymentMatcher.Report report = PaymentMatcher.match(
                payments,
                repository,
                merchant,
                usdtMaster,
                usdtWallet,
                properties.isAcceptOverpayment(),
                properties.getClockSkew(),
                properties.getExpiryGrace());
        for (PaymentMatcher.Rejected rejected : report.rejected()) {
            log.warn("Ignored a transfer for order {} ({}): {}", rejected.orderId(), rejected.txHash(), rejected.reason());
        }
        for (PaymentMatcher.Accepted accepted : report.accepted()) {
            settle(accepted);
        }
    }

    private void settle(PaymentMatcher.Accepted accepted) {
        Invoice invoice = accepted.invoice();
        IncomingPayment payment = accepted.payment();
        Instant paidAt = Instant.ofEpochSecond(payment.timestamp());
        String sender = payment.sender() == null ? null : payment.sender().toRaw();
        String txHash = payment.txHash() == null ? payment.eventId() : payment.txHash();
        boolean won = repository.markPaid(invoice, txHash, payment.eventId(), sender, paidAt);
        if (!won) {
            return;
        }
        log.info("Payment accepted for order {} ({} {}, tx {})", invoice.getOrderId(), invoice.getAmount(), invoice.getCurrency(), txHash);
        try {
            publisher.publishEvent(new TonPaymentSuccessEvent(this, invoice, accepted.late()));
        } catch (RuntimeException e) {
            log.error("Order {} is paid on-chain, but a listener threw. The event will not be published again.", invoice.getOrderId(), e);
        }
    }

    private void ensureUsdtWallet() {
        if (!acceptsUsdt || usdtWallet != null) {
            return;
        }
        Optional<TonAddress> resolved = client.resolveJettonWallet(usdtMaster, merchant);
        if (resolved.isPresent()) {
            usdtWallet = resolved.get();
            log.info("Merchant USDT jetton wallet is {}", usdtWallet.toRaw());
            return;
        }
        if (!warnedAboutWallet) {
            warnedAboutWallet = true;
            log.warn("TonAPI did not return the merchant USDT wallet yet. USDT payments stay pending until get_wallet_address succeeds");
        }
    }
}
