package dev.springton;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.springton.address.KnownAssets;
import dev.springton.address.TonAddress;
import dev.springton.api.TonApiClient;
import dev.springton.monitor.TonPaymentMonitor;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentFlowTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final TonAddress merchant = TonAddress.parse("0:" + "ab".repeat(32));
    private final TonAddress usdtMaster = TonAddress.parse(KnownAssets.USDT_MAINNET);
    private final TonAddress jettonWallet = TonAddress.parse("0:" + "cd".repeat(32));
    private final TonAddress sender = TonAddress.parse("0:" + "11".repeat(32));

    @Test
    void invoiceCarriesAMemoLinkAndQr() {
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(new BigDecimal("15.00"), Currency.USDT, "order_777");

        assertEquals("order_777", invoice.getOrderId());
        assertTrue(invoice.getMemo().startsWith("pay-"));
        assertTrue(invoice.getPaymentLink().startsWith("ton://transfer/"));
        assertTrue(invoice.getPaymentLink().contains("jetton=" + KnownAssets.USDT_MAINNET));
        assertTrue(invoice.getPaymentLink().contains("amount=15000000"));
        assertTrue(invoice.getPaymentLink().contains("text=" + invoice.getMemo()));
        assertTrue(invoice.getTonkeeperLink().contains(invoice.getMemo()));
        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());
        byte[] png = invoice.getQrPng();
        assertTrue(png.length > 100);
        assertArrayEquals(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}, new byte[]{png[0], png[1], png[2], png[3]});
        assertEquals(invoice.getMemo(), harness.service.createInvoice(new BigDecimal("15.00"), Currency.USDT, "order_777").getMemo());
    }

    @Test
    void tonInvoiceDoesNotAskForAJetton() {
        Invoice invoice = harness().service.createInvoice(new BigDecimal("1.5"), Currency.TON, "order_ton");
        assertTrue(invoice.getPaymentLink().contains("amount=1500000000"));
        assertFalse(invoice.getPaymentLink().contains("jetton="));
    }

    @Test
    void rejectsTooManyDecimalPlacesAndADisabledAsset() {
        Harness harness = harness();
        assertThrows(IllegalArgumentException.class,
                () -> harness.service.createInvoice(new BigDecimal("15.0000001"), Currency.USDT, "too-precise"));
        harness.properties.setAcceptedAssets(List.of(Currency.USDT));
        assertThrows(TonPaymentException.class,
                () -> harness.service.createInvoice(BigDecimal.ONE, Currency.TON, "ton-disabled"));
    }

    @Test
    void officialUsdtSettlesTheOrderOnce() {
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_777");
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "15000000", usdtMaster, jettonWallet, false));
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "15000000", usdtMaster, jettonWallet, false));

        harness.monitor.checkNow();
        harness.monitor.checkNow();

        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
        assertEquals(1, harness.events.size());
        assertEquals("order_777", harness.events.get(0).getOrderId());
        assertEquals(Currency.USDT, harness.events.get(0).getCurrency());
        assertEquals(sender.toRaw(), harness.events.get(0).getSenderAddress());
        assertTrue(harness.events.get(0).getTxHash().startsWith("tx-"));
        assertThrows(TonPaymentException.class,
                () -> harness.service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_777"));
    }

    @Test
    void fakeUsdtAndWrongWalletAndWrongAmountDoNotSettle() {
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_fake");
        TonAddress fakeMaster = TonAddress.parse("0:" + "ee".repeat(32));
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "15000000", fakeMaster, jettonWallet, false));
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "15000000", usdtMaster, sender, false));
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "14999999", usdtMaster, jettonWallet, false));
        harness.client.pages.add(usdtEvent(invoice.getMemo(), "15000001", usdtMaster, jettonWallet, false));

        harness.monitor.checkNow();
        harness.monitor.checkNow();
        harness.monitor.checkNow();
        harness.monitor.checkNow();

        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());
        assertTrue(harness.events.isEmpty());
    }

    @Test
    void usdtWaitsUntilTheMerchantJettonWalletIsKnown() {
        Harness harness = harness();
        harness.client.setWallet(null);
        Invoice invoice = harness.service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_wait_wallet");
        ObjectNode payment = usdtEvent(invoice.getMemo(), "15000000", usdtMaster, jettonWallet, false);
        harness.client.pages.add(payment);

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());

        harness.client.setWallet(jettonWallet);
        harness.client.pages.add(payment);
        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
        assertEquals(1, harness.events.size());
    }

    @Test
    void tonTransferDoesNotPayAUsdtInvoice() {
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_mix");
        harness.client.pages.add(tonEvent(invoice.getMemo(), 15_000_000_000L));

        harness.monitor.checkNow();

        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());
        assertTrue(harness.events.isEmpty());
    }

    @Test
    void unfinishedTransferWaitsUntilItIsFinal() {
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(BigDecimal.ONE, Currency.TON, "order_wait");
        harness.client.pages.add(tonEvent(invoice.getMemo(), 1_000_000_000L, true));
        harness.client.pages.add(tonEvent(invoice.getMemo(), 1_000_000_000L, false));

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
        assertEquals(1, harness.events.size());
    }

    @Test
    void overpaymentSettlesWhenAcceptOverpaymentIsEnabled() {
        Harness harness = harness();
        harness.properties.setAcceptOverpayment(true);
        Invoice invoice = harness.service.createInvoice(BigDecimal.ONE, Currency.TON, "order_over");
        // Send 2 TON instead of 1 TON
        harness.client.pages.add(tonEvent(invoice.getMemo(), 2_000_000_000L));

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
        assertEquals(1, harness.events.size());
    }

    @Test
    void overpaymentIsRejectedWhenFlagIsOff() {
        Harness harness = harness();
        harness.properties.setAcceptOverpayment(false);
        Invoice invoice = harness.service.createInvoice(BigDecimal.ONE, Currency.TON, "order_over_off");
        harness.client.pages.add(tonEvent(invoice.getMemo(), 2_000_000_000L));

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PENDING, invoice.getStatus());
        assertTrue(harness.events.isEmpty());
    }

    @Test
    void paymentTimestampedBeforeInvoiceButWithinClockSkewIsAccepted() {
        // A chain timestamp slightly before the invoice was created is legitimate
        // when the client's clock is ahead of the chain clock.
        Harness harness = harness();
        Invoice invoice = harness.service.createInvoice(BigDecimal.ONE, Currency.TON, "order_skew");
        // Build an event whose timestamp is 90 seconds before invoice creation
        // (invoice TTL = 30 min, clockSkew default = 2 min — 90 s < 2 min, so accepted).
        long slightlyBefore = invoice.getCreatedAt().minusSeconds(90).getEpochSecond();
        ObjectNode root = mapper.createObjectNode();
        ObjectNode event = root.putArray("events").addObject();
        event.put("event_id", "evt-skew");
        event.put("timestamp", slightlyBefore);
        event.put("lt", 9000L);
        event.put("in_progress", false);
        event.put("is_scam", false);
        ObjectNode action = event.putArray("actions").addObject();
        action.put("type", "TonTransfer");
        action.put("status", "ok");
        ObjectNode body = action.putObject("TonTransfer");
        body.put("amount", 1_000_000_000L);
        body.put("comment", invoice.getMemo());
        body.putObject("sender").put("address", sender.toRaw());
        body.putObject("recipient").put("address", merchant.toRaw());
        action.putArray("base_transactions").add("tx-skew");
        harness.client.pages.add(root);

        harness.monitor.checkNow();
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
    }

    @Test
    void reusesExpiredInvoiceDuringGraceWindowAndCreatesNewAfterGrace() {
        TonPaymentProperties properties = new TonPaymentProperties();
        properties.setMerchantWallet(merchant.toRaw());
        properties.setInvoiceTtl(Duration.ofMinutes(30));
        properties.setExpiryGrace(Duration.ofMinutes(3));
        InMemoryInvoiceRepository repository = new InMemoryInvoiceRepository();

        Instant t0 = Instant.parse("2026-12-31T10:00:00Z");
        Instant[] current = {t0};
        Clock clock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return current[0];
            }
        };

        DefaultTonPaymentService service = new DefaultTonPaymentService(properties, repository, clock);
        Invoice first = service.createInvoice(new BigDecimal("10"), Currency.USDT, "order_grace");

        // 1 minute past invoice-ttl, still inside the 3-minute expiry-grace window.
        current[0] = t0.plus(Duration.ofMinutes(31));
        assertEquals(InvoiceStatus.EXPIRED, first.getStatus());
        Invoice duringGrace = service.createInvoice(new BigDecimal("10"), Currency.USDT, "order_grace");
        assertEquals(first.getId(), duringGrace.getId());

        // Past invoice-ttl + expiry-grace: a fresh invoice with a new memo is issued.
        current[0] = t0.plus(Duration.ofMinutes(34));
        Invoice afterGrace = service.createInvoice(new BigDecimal("10"), Currency.USDT, "order_grace");
        assertFalse(first.getId().equals(afterGrace.getId()));
        assertFalse(first.getMemo().equals(afterGrace.getMemo()));
    }

    private ObjectNode usdtEvent(String memo, String amount, TonAddress master, TonAddress wallet, boolean inProgress) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode event = root.putArray("events").addObject();
        event.put("event_id", "evt-" + memo);
        event.put("timestamp", Instant.now().getEpochSecond());
        event.put("lt", 5000);
        event.put("in_progress", inProgress);
        event.put("is_scam", false);
        ObjectNode action = event.putArray("actions").addObject();
        action.put("type", "JettonTransfer");
        action.put("status", "ok");
        ObjectNode body = action.putObject("JettonTransfer");
        body.put("amount", amount);
        body.put("comment", memo);
        body.putObject("sender").put("address", sender.toRaw());
        body.putObject("recipient").put("address", merchant.toRaw());
        body.put("recipients_wallet", wallet.toRaw());
        ObjectNode jetton = body.putObject("jetton");
        jetton.put("address", master.toRaw());
        jetton.put("symbol", "USD₮");
        jetton.put("decimals", 6);
        action.putArray("base_transactions").add("tx-" + memo);
        return root;
    }

    private ObjectNode tonEvent(String memo, long nanotons) {
        return tonEvent(memo, nanotons, false);
    }

    private ObjectNode tonEvent(String memo, long nanotons, boolean inProgress) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode event = root.putArray("events").addObject();
        event.put("event_id", "evt-ton-" + memo);
        event.put("timestamp", Instant.now().getEpochSecond());
        event.put("lt", 7000);
        event.put("in_progress", inProgress);
        event.put("is_scam", false);
        ObjectNode action = event.putArray("actions").addObject();
        action.put("type", "TonTransfer");
        action.put("status", "ok");
        ObjectNode body = action.putObject("TonTransfer");
        body.put("amount", nanotons);
        body.put("comment", memo);
        body.putObject("sender").put("address", sender.toRaw());
        body.putObject("recipient").put("address", merchant.toRaw());
        action.putArray("base_transactions").add("tx-ton-" + memo);
        return root;
    }

    private Harness harness() {
        TonPaymentProperties properties = new TonPaymentProperties();
        properties.setMerchantWallet(merchant.toRaw());
        properties.setApiKey("test-key");
        properties.setAcceptedAssets(new java.util.ArrayList<>(List.of(Currency.TON, Currency.USDT)));
        properties.setNetwork(Network.MAINNET);
        InMemoryInvoiceRepository repository = new InMemoryInvoiceRepository();
        DefaultTonPaymentService service = new DefaultTonPaymentService(properties, repository, Clock.systemUTC());
        ScriptedTonApiClient client = new ScriptedTonApiClient(jettonWallet);
        List<TonPaymentSuccessEvent> events = new ArrayList<>();
        TonPaymentMonitor monitor = new TonPaymentMonitor(properties, client, repository, event -> {
            if (event instanceof TonPaymentSuccessEvent success) {
                events.add(success);
            }
        }, Clock.systemUTC());
        return new Harness(properties, service, client, monitor, events);
    }

    private record Harness(TonPaymentProperties properties,
                           DefaultTonPaymentService service,
                           ScriptedTonApiClient client,
                           TonPaymentMonitor monitor,
                           List<TonPaymentSuccessEvent> events) {
    }

    private static final class ScriptedTonApiClient implements TonApiClient {
        private final Queue<ObjectNode> pages = new ArrayDeque<>();
        private TonAddress wallet;

        private ScriptedTonApiClient(TonAddress wallet) {
            this.wallet = wallet;
        }

        private void setWallet(TonAddress wallet) {
            this.wallet = wallet;
        }

        @Override
        public com.fasterxml.jackson.databind.JsonNode getEvents(String accountId, Long afterLt, Long beforeLt, String sortOrder, int limit) {
            ObjectNode page = pages.poll();
            if (page == null) {
                ObjectNode empty = new ObjectMapper().createObjectNode();
                empty.putArray("events");
                return empty;
            }
            return page;
        }

        @Override
        public Optional<TonAddress> resolveJettonWallet(TonAddress jettonMaster, TonAddress owner) {
            return Optional.ofNullable(wallet);
        }
    }
}
